package com.example.intelligent_cv_matching_ai_agent.util.shared.resume;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.util.admin.resume.ResumeTemplatePdfLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.poi.openxml4j.opc.TargetMode;
import org.apache.poi.sl.usermodel.PictureData.PictureType;
import org.apache.poi.sl.usermodel.PlaceableShape;
import org.apache.poi.sl.usermodel.TextParagraph.TextAlign;
import org.apache.poi.sl.usermodel.TextShape.TextAutofit;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFGroupShape;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xslf.usermodel.XSLFTextParagraph;
import org.apache.poi.xslf.usermodel.XSLFTextRun;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.openxmlformats.schemas.presentationml.x2006.main.CTShape;

public final class ResumePowerPoint {

    public static final String MIME = "application/vnd.openxmlformats-officedocument.presentationml.presentation";

    private static final Pattern FIELD =
        Pattern.compile("\\{\\{\\s*([a-zA-Z][a-zA-Z0-9]*|custom:[\\p{L}\\p{N} _-]{1,60}?)\\s*}}");

    private static final Pattern COLOR = Pattern.compile("color:#([0-9a-f]{6});");

    private static final Pattern SIZE = Pattern.compile("font-size:([0-9.]+)pt;");

    private static final Pattern CUSTOM_FIELD = Pattern.compile("custom:[\\p{L}\\p{N} _-]{1,60}");

    private static final String FIELD_FRAME_PREFIX = "CCV field frame ";

    public record FieldInsertion(
        int slide,
        int paragraph,
        String field,
        String mode,
        Integer sourceParagraph
    ) {

        public FieldInsertion(
            int slide,
            int paragraph,
            String field,
            String mode) {
            this(slide, paragraph, field, mode, null);
        }
    }

    public record AddedField(
        int slide,
        String field,
        double x,
        double y,
        Double width,
        Double height
    ) {

        public AddedField(
            int slide,
            String field,
            double x,
            double y) {
            this(slide, field, x, y, null, null);
        }
    }

    public record FieldFrame(
        int shapeId,
        int paragraph,
        String field,
        double x,
        double y,
        double width,
        double height
    ) {
    }

    public record FrameChange(
        int slide,
        int shapeId,
        String field,
        double x,
        double y,
        double width,
        double height
    ) {
    }

    public record TextRegion(
        int paragraph,
        double x,
        double y,
        double width,
        double height
    ) {
    }

    public record SlidePreview(
        String image,
        int width,
        int height,
        List<TextRegion> regions,
        List<FieldFrame> frames
    ) {
    }

    private ResumePowerPoint() {
    }

    public static List<List<List<String>>> inspect(
        byte[] bytes) {
        try (var document = open(bytes)) {
            return document.getSlides().stream()
                .map(
                    slide -> paragraphs(slide.getShapes())
                        .map(paragraph -> paragraph.getTextRuns().stream().map(XSLFTextRun::getRawText).toList())
                        .filter(runs -> !runs.isEmpty()).toList()
                ).toList();
        } catch (IOException error) {
            throw ApiException.badRequest("Could not read PowerPoint");
        }
    }

    public static String text(
        byte[] bytes) {
        String text = String
            .join("\n", inspect(bytes).stream().flatMap(List::stream).map(runs -> String.join("", runs)).toList());
        if (text.length() > 200_000) {
            throw ApiException.badRequest("PowerPoint text exceeds 200,000 characters");
        }
        return text;
    }

    public static void validateTemplate(
        byte[] bytes) {
        if (FIELD.matcher(text(bytes)).results().noneMatch(match -> "fullName".equals(match.group(1)))) {
            throw ApiException.badRequest("Add the {{fullName}} field to the PowerPoint template before saving");
        }
    }

    public record TemplateForm(
        String format,
        List<String> fields,
        int slideCount
    ) {
    }

    public static TemplateForm templateForm(
        byte[] bytes) {
        var slides = inspect(bytes);
        var standard = ResumeWordDocument.fieldsFor(Map.of());
        var fields = slides.stream().flatMap(List::stream).flatMap(row -> FIELD.matcher(String.join("", row)).results())
            .map(match -> match.group(1).strip())
            .filter(
                key -> standard.containsKey(key) || CUSTOM_FIELD.matcher(key).matches()
                    || ResumeWordDocument.isListField(key)
            ).distinct().toList();
        return new TemplateForm("pptx", fields, slides.size());
    }

    public static byte[] edit(
        byte[] bytes,
        List<List<List<String>>> edits) {
        return edit(bytes, edits, List.of());
    }

    public static byte[] edit(
        byte[] bytes,
        List<List<List<String>>> edits,
        List<AddedField> additions) {
        return edit(bytes, edits, additions, List.of());
    }

    public static byte[] edit(
        byte[] bytes,
        List<List<List<String>>> edits,
        List<AddedField> additions,
        List<FrameChange> moves) {
        return edit(bytes, edits, additions, moves, null);
    }

    public static byte[] edit(
        byte[] bytes,
        List<List<List<String>>> edits,
        List<AddedField> additions,
        List<FrameChange> moves,
        FieldInsertion insertion) {
        if (edits == null || edits.toString().length() > 400_000) {
            throw ApiException.badRequest("Invalid PowerPoint changes");
        }
        if (additions == null || moves == null || additions.size() > 100 || moves.size() > 100) {
            throw ApiException.badRequest("Too many PowerPoint frames changed in one edit");
        }
        try (var document = open(bytes)) {
            if (edits.size() != document.getSlides().size()) {
                throw ApiException.badRequest("PowerPoint slide count changed");
            }
            var movedBoxes = new ArrayList<XSLFTextBox>();
            for (FrameChange move : moves) {
                if (move == null || move.slide() < 0 || move.slide() >= document.getSlides().size()
                    || !("".equals(move.field()) || isFieldKey(move.field()))) {
                    throw ApiException.badRequest("Invalid PowerPoint frame change");
                }
                var box = document.getSlides().get(move.slide()).getShapes().stream()
                    .filter(shape -> shape.getShapeId() == move.shapeId()).filter(XSLFTextBox.class::isInstance)
                    .map(XSLFTextBox.class::cast).filter(shape -> frameField(shape) != null).findFirst()
                    .orElseThrow(() -> ApiException.badRequest("PowerPoint frame not found"));
                movedBoxes.add(box);
            }
            for (int slideIndex = 0; slideIndex < edits.size(); slideIndex++) {
                var slide = document.getSlides().get(slideIndex);
                var paragraphs = paragraphs(slide.getShapes()).filter(p -> !p.getTextRuns().isEmpty()).toList();
                var updated = edits.get(slideIndex);
                if (updated == null || updated.size() != paragraphs.size()) {
                    throw ApiException.badRequest("PowerPoint text layout changed");
                }
                for (int index = 0; index < updated.size(); index++) {
                    var runs = paragraphs.get(index).getTextRuns();
                    var values = updated.get(index);
                    if (values == null || values.size() != runs.size()
                        || values.stream().anyMatch(java.util.Objects::isNull)) {
                        throw ApiException.badRequest("PowerPoint text runs changed");
                    }
                    for (int run = 0; run < runs.size(); run++) {
                        if (!values.get(run).equals(runs.get(run).getRawText())) {
                            runs.get(run).setText(values.get(run));
                        }
                    }
                }
            }
            for (int index = 0; index < moves.size(); index++) {
                FrameChange move = moves.get(index);
                XSLFTextBox box = movedBoxes.get(index);
                box.setAnchor(frameBounds(document.getPageSize(), move.x(), move.y(), move.width(), move.height()));
                if (!move.field().equals(frameField(box))) {
                    var runs = box.getTextParagraphs().stream().flatMap(row -> row.getTextRuns().stream()).toList();
                    runs.getFirst().setText(move.field().isEmpty() ? "" : "{{" + move.field() + "}}");
                    runs.stream().skip(1).forEach(run -> run.setText(""));
                    markFieldFrame(box);
                }
            }
            for (AddedField field : additions) {
                addField(document, field);
            }
            if (insertion != null) {
                insertField(document, insertion);
            }
            return write(document);
        } catch (IOException error) {
            throw ApiException.badRequest("Could not save PowerPoint");
        }
    }

    private static void insertField(
        XMLSlideShow document,
        FieldInsertion insertion) {
        if (insertion.slide() < 0 || insertion.slide() >= document.getSlides().size()) {
            throw ApiException.badRequest("Invalid PowerPoint field insertion");
        }
        var slide = document.getSlides().get(insertion.slide());
        var rows = paragraphs(slide.getShapes()).filter(row -> !row.getTextRuns().isEmpty()).toList();
        if (insertion.paragraph() < 0 || insertion.paragraph() >= rows.size()) {
            throw ApiException.badRequest("Select a PowerPoint text paragraph first");
        }
        var row = rows.get(insertion.paragraph());
        var shape = row.getParentShape();
        if ("merge".equals(insertion.mode())) {
            Integer source = insertion.sourceParagraph();
            if (source == null || source < 0 || source >= rows.size() || source == insertion.paragraph()) {
                throw ApiException.badRequest("Select two different text paragraphs on the same slide");
            }
            mergeParagraphs(slide, row, rows.get(source));
            return;
        }
        if (!isFieldKey(insertion.field())) {
            throw ApiException.badRequest("Invalid PowerPoint field insertion");
        }
        if ("inline".equals(insertion.mode())) {
            var previous = row.getTextRuns().getLast();
            var run = row.addNewTextRun();
            run.setText((row.getText().isBlank() ? "" : "  ") + "{{" + insertion.field() + "}}");
            run.setFontSize(previous.getFontSize());
            run.setFontFamily(previous.getFontFamily());
            run.setBold(previous.isBold());
            run.setItalic(previous.isItalic());
            shape.setWordWrap(false);
            shape.setTextAutofit(TextAutofit.NORMAL);
            if (slide.getShapes().contains(shape)) {
                var anchor = shape.getAnchor();
                double right =
                    slide.getShapes().stream().filter(other -> other != shape && other instanceof PlaceableShape<?, ?>)
                        .map(other -> ((PlaceableShape<?, ?>) other).getAnchor())
                        .filter(
                            other -> other != null && other.getX() > anchor.getMaxX() && other.getY() < anchor.getMaxY()
                                && other.getMaxY() > anchor.getY()
                        ).mapToDouble(Rectangle2D::getX).min().orElse(document.getPageSize().width);
                double rightSpace = Math.max(0, right - anchor.getMaxX() - 4);
                double leftSpace = Math.max(0, anchor.getX() - 4);
                for (var other : slide.getShapes()) {
                    if (other != shape && other instanceof PlaceableShape<?, ?> placeable) {
                        var bounds = placeable.getAnchor();
                        if (bounds != null && bounds.getMaxX() <= anchor.getX() && bounds.getY() < anchor.getMaxY()
                            && bounds.getMaxY() > anchor.getY()) {
                            leftSpace = Math.min(leftSpace, Math.max(0, anchor.getX() - bounds.getMaxX() - 4));
                        }
                    }
                }
                double expandLeft = row.getTextAlign() == TextAlign.CENTER
                    ? Math.min(leftSpace, rightSpace)
                    : row.getTextAlign() == TextAlign.RIGHT ? leftSpace : 0;
                double expandRight = row.getTextAlign() == TextAlign.CENTER
                    ? expandLeft
                    : row.getTextAlign() == TextAlign.RIGHT ? 0 : rightSpace;
                shape.setAnchor(
                    new Rectangle2D.Double(
                        anchor.getX() - expandLeft,
                        anchor.getY(),
                        anchor.getWidth() + expandLeft + expandRight,
                        anchor.getHeight()
                    )
                );
            }
            return;
        }
        if (!"below".equals(insertion.mode()) || !slide.getShapes().contains(shape)) {
            throw ApiException.badRequest("Select a text box on the slide to insert a row below it");
        }
        var size = document.getPageSize();
        var anchor = shape.getAnchor();
        double gap = 3;
        double height = 16;
        double y = anchor.getY()
            + Math.max(anchor.getHeight(), shape.getTextHeight() + shape.getTopInset() + shape.getBottomInset()) + gap;
        double cutoff = anchor.getY() + Math.min(6, anchor.getHeight() * .35);
        var following =
            slide.getShapes().stream().filter(other -> other != shape && other instanceof PlaceableShape<?, ?>)
                .map(other -> (PlaceableShape<?, ?>) other)
                .filter(other -> other.getAnchor() != null && other.getAnchor().getY() >= cutoff - .5).toList();
        double next = following.stream().mapToDouble(other -> other.getAnchor().getY()).min().orElse(size.height);
        double shift = Math.max(0, y + height + gap - next);
        double bottom = following.stream().mapToDouble(other -> other.getAnchor().getMaxY()).max().orElse(0);
        if (y + height > size.height || (shift > 0 && bottom + shift > size.height)) {
            throw ApiException
                .badRequest("There is not enough room below this line. Choose another line or add a slide.");
        }
        if (shift > 0) {
            for (var other : following) {
                var bounds = other.getAnchor();
                other.setAnchor(
                    new Rectangle2D.Double(bounds.getX(), bounds.getY() + shift, bounds.getWidth(), bounds.getHeight())
                );
            }
        }
        double x = Math.clamp(anchor.getX(), 0, size.width - 1);
        double width = Math.min(size.width - x, Math.max(anchor.getWidth(), 80));
        addField(
            document,
            new AddedField(
                insertion.slide(),
                insertion.field(),
                x / size.width,
                y / size.height,
                width / size.width,
                height / size.height
            )
        );
    }

    private static void mergeParagraphs(
        org.apache.poi.xslf.usermodel.XSLFSlide slide,
        XSLFTextParagraph destination,
        XSLFTextParagraph source) {
        var destinationShape = destination.getParentShape();
        var sourceShape = source.getParentShape();
        String destinationText = destination.getText();
        String sourceText = source.getText();
        var existing = FIELD.matcher(destinationText).results().map(match -> match.group(1).strip())
            .collect(java.util.stream.Collectors.toSet());
        var duplicateFields =
            FIELD.matcher(sourceText).results().filter(match -> existing.contains(match.group(1).strip())).toList();
        if (!destinationText.strip().equals(sourceText.strip())) {
            int offset = 0;
            boolean appended = false;
            for (var sourceRun : source.getTextRuns()) {
                String value = sourceRun.getRawText();
                int end = offset + value.length();
                for (var duplicate : duplicateFields.reversed()) {
                    int start = Math.max(offset, duplicate.start());
                    int stop = Math.min(end, duplicate.end());
                    if (start < stop) {
                        value = value.substring(0, start - offset) + value.substring(stop - offset);
                    }
                }
                offset = end;
                if (!appended && value.isBlank()) {
                    continue;
                }
                var run = destination.addNewTextRun();
                run.setText(
                    (!appended && !destinationText.isBlank() ? " " : "") + (!appended ? value.stripLeading() : value)
                );
                run.setFontFamily(sourceRun.getFontFamily());
                run.setFontSize(sourceRun.getFontSize());
                run.setBold(sourceRun.isBold());
                run.setItalic(sourceRun.isItalic());
                appended = true;
            }
        }
        if (destinationShape != sourceShape && sourceShape instanceof XSLFTextBox
            && sourceShape.getTextParagraphs().stream().allMatch(row -> row == source || row.getText().isBlank())
            && slide.getShapes().contains(sourceShape)) {
            slide.removeShape(sourceShape);
        } else if (sourceShape.getTextParagraphs().size() > 1) {
            sourceShape.removeTextParagraph(source);
        } else {
            source.getTextRuns().forEach(run -> run.setText(""));
        }
        destinationShape.setTextAutofit(TextAutofit.NORMAL);
    }

    private static void addField(
        XMLSlideShow document,
        AddedField field) {
        if (field == null || field.slide() < 0 || field.slide() >= document.getSlides().size()
            || !("".equals(field.field()) || isFieldKey(field.field()))) {
            throw ApiException.badRequest("Invalid PowerPoint field placement");
        }
        var size = document.getPageSize();
        double width = field.width() == null ? Math.min(1, Math.max(80d / size.width, .34)) : field.width();
        double height = field.height() == null ? Math.min(1, 26d / size.height) : field.height();
        var box = document.getSlides().get(field.slide()).createTextBox();
        markFieldFrame(box);
        box.setAnchor(frameBounds(size, field.x(), field.y(), width, height));
        box.setInsets(new org.apache.poi.sl.usermodel.Insets2D(0, 0, 0, 0));
        var run = box.setText(field.field().isEmpty() ? "" : "{{" + field.field() + "}}");
        run.setFontSize(12d);
        run.setFontFamily("Arial");
    }

    private static boolean isFieldKey(
        String key) {
        return key != null && (ResumeWordDocument.fieldsFor(Map.of()).containsKey(key)
            || CUSTOM_FIELD.matcher(key).matches() || ResumeWordDocument.isListField(key));
    }

    private static String frameField(
        XSLFTextBox box) {
        String text = box.getText().strip();
        var matcher = FIELD.matcher(text);
        if (matcher.matches() && isFieldKey(matcher.group(1).strip())) {
            return matcher.group(1).strip();
        }
        return text.isEmpty() && box.getShapeName().startsWith(FIELD_FRAME_PREFIX) ? "" : null;
    }

    private static void markFieldFrame(
        XSLFTextBox box) {
        ((CTShape) box.getXmlObject()).getNvSpPr().getCNvPr().setName(FIELD_FRAME_PREFIX + box.getShapeId());
    }

    private static Rectangle2D frameBounds(
        Dimension size,
        double x,
        double y,
        double width,
        double height) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(width) || !Double.isFinite(height) || x < 0
            || y < 0 || x > 1 || y > 1 || width <= 0 || height <= 0 || width > 1 || height > 1) {
            throw ApiException.badRequest("Invalid PowerPoint frame bounds");
        }
        return new Rectangle2D.Double(
            Math.min(x, 1 - width) * size.width,
            Math.min(y, 1 - height) * size.height,
            width * size.width,
            height * size.height
        );
    }

    public static SlidePreview preview(
        byte[] bytes,
        int slideIndex) {
        return preview(bytes, slideIndex, false);
    }

    public static SlidePreview preview(
        byte[] bytes,
        int slideIndex,
        boolean frameEditor) {
        try (var document = open(bytes); var imageBytes = new ByteArrayOutputStream()) {
            if (slideIndex < 0 || slideIndex >= document.getSlides().size()) {
                throw ApiException.badRequest("PowerPoint slide not found");
            }
            var slide = document.getSlides().get(slideIndex);
            var size = document.getPageSize();
            if (size.width < 1 || size.height < 1 || size.width > 14400 || size.height > 14400) {
                throw ApiException.badRequest("Unsupported PowerPoint slide dimensions");
            }
            var regions = new ArrayList<TextRegion>();
            collectRegions(slide.getShapes(), new AffineTransform(), size, regions);
            var frames = new ArrayList<FieldFrame>();
            if (frameEditor) {
                var rows = paragraphs(slide.getShapes()).filter(row -> !row.getTextRuns().isEmpty()).toList();
                for (var shape : slide.getShapes()) {
                    if (shape instanceof XSLFTextBox box) {
                        String field = frameField(box);
                        var boxRows =
                            box.getTextParagraphs().stream().filter(row -> !row.getTextRuns().isEmpty()).toList();
                        var anchor = box.getAnchor();
                        if (field != null && boxRows.size() == 1 && anchor.getWidth() > 0 && anchor.getHeight() > 0) {
                            int paragraph = rows.indexOf(boxRows.getFirst());
                            frames.add(
                                new FieldFrame(
                                    box.getShapeId(),
                                    paragraph,
                                    field,
                                    anchor.getX() / size.width,
                                    anchor.getY() / size.height,
                                    anchor.getWidth() / size.width,
                                    anchor.getHeight() / size.height
                                )
                            );
                            boxRows.getFirst().getTextRuns().forEach(run -> run.setText(""));
                        }
                    }
                }
            }
            double scale = Math.min(2, 1200d / Math.max(size.width, size.height));
            int width = Math.max(1, (int) Math.round(size.width * scale));
            int height = Math.max(1, (int) Math.round(size.height * scale));
            var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            var graphics = image.createGraphics();
            try {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(0, 0, width, height);
                graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                graphics.scale(scale, scale);
                slide.draw(graphics);
                ImageIO.write(image, "png", imageBytes);
            } finally {
                graphics.dispose();
                image.flush();
            }
            String imageData = "data:image/png;base64," + Base64.getEncoder().encodeToString(imageBytes.toByteArray());
            return new SlidePreview(imageData, size.width, size.height, regions, frames);
        } catch (IOException | RuntimeException error) {
            if (error instanceof ApiException failure) {
                throw failure;
            }
            throw ApiException.badRequest("Could not render the PowerPoint slide");
        }
    }

    private static void collectRegions(
        List<XSLFShape> shapes,
        AffineTransform transform,
        Dimension size,
        List<TextRegion> regions) {
        for (var shape : shapes) {
            switch (shape) {
                case XSLFTextShape text -> addRegions(text, transform, size, regions);
                case XSLFGroupShape group -> {
                    var anchor = group.getAnchor();
                    var inner = group.getInteriorAnchor();
                    var nested = new AffineTransform(transform);
                    nested.translate(anchor.getX(), anchor.getY());
                    if (inner.getWidth() != 0 && inner.getHeight() != 0) {
                        nested.scale(anchor.getWidth() / inner.getWidth(), anchor.getHeight() / inner.getHeight());
                    }
                    nested.translate(-inner.getX(), -inner.getY());
                    collectRegions(group.getShapes(), nested, size, regions);
                }
                case XSLFTable table -> table.getRows()
                    .forEach(row -> row.getCells().forEach(cell -> addRegions(cell, transform, size, regions)));
                default -> {
                }
            }
        }
    }

    private static void addRegions(
        XSLFTextShape text,
        AffineTransform transform,
        Dimension size,
        List<TextRegion> regions) {
        var rows = text.getTextParagraphs().stream().filter(paragraph -> !paragraph.getTextRuns().isEmpty()).toList();
        if (rows.isEmpty()) {
            return;
        }
        var local = text.getAnchor();
        // PowerPoint can draw a wrapped last line below the nominal shape bounds.
        double renderedHeight = text.getTextHeight() + text.getTopInset() + text.getBottomInset();
        var visible = new Rectangle2D.Double(
            local.getX(),
            local.getY(),
            local.getWidth(),
            Math.max(local.getHeight(), renderedHeight)
        );
        var anchor = transform.createTransformedShape(visible).getBounds2D();
        double height = Math.max(7, anchor.getHeight() / rows.size());
        for (int index = 0; index < rows.size(); index++) {
            regions.add(
                new TextRegion(
                    regions.size(),
                    anchor.getX() / size.width,
                    (anchor.getY() + height * index) / size.height,
                    Math.max(7, anchor.getWidth()) / size.width,
                    height / size.height
                )
            );
        }
    }

    public static byte[] fill(
        byte[] bytes,
        Map<String, Object> data) {
        return fill(bytes, data, Map.of());
    }

    public static byte[] fill(
        byte[] bytes,
        Map<String, Object> data,
        Map<String, Object> customFields) {
        var fields = ResumeWordDocument.fieldsFor(data);
        customFields.forEach(
            (
                key,
                value) -> {
                if (CUSTOM_FIELD.matcher(key).matches() && value instanceof String text) {
                    fields.put(key, text);
                }
            }
        );
        try (var document = open(bytes)) {
            for (var slide : document.getSlides()) {
                paragraphs(slide.getShapes()).forEach(paragraph -> {
                    var content =
                        String.join("", paragraph.getTextRuns().stream().map(XSLFTextRun::getRawText).toList());
                    ResumeWordDocument.addListFields(fields, data, content);
                    fillParagraph(paragraph, fields);
                });
            }
            return write(document);
        } catch (IOException error) {
            throw ApiException.badRequest("Could not fill PowerPoint template");
        }
    }

    private static void fillParagraph(
        XSLFTextParagraph paragraph,
        Map<String, String> fields) {
        var runs = paragraph.getTextRuns();
        String content = String.join("", runs.stream().map(XSLFTextRun::getRawText).toList());
        var matches = FIELD.matcher(content).results()
            .filter(
                match -> fields.containsKey(match.group(1).strip())
                    || CUSTOM_FIELD.matcher(match.group(1).strip()).matches()
            ).toList();
        for (var match : matches.reversed()) {
            String field = match.group(1).strip();
            String replacement = ResumeWordDocument.reuseFirstSkillBullet(
                field,
                fields.getOrDefault(field, ""),
                content.substring(0, match.start()),
                paragraph.isBullet()
            );
            int position = 0;
            for (var run : runs) {
                String value = run.getRawText();
                int end = position + value.length();
                if (position < match.end() && end > match.start()) {
                    int from = Math.max(0, match.start() - position);
                    int to = Math.min(value.length(), match.end() - position);
                    String inserted = position <= match.start() ? replacement : "";
                    run.setText(value.substring(0, from) + inserted + value.substring(to));
                }
                position = end;
            }
        }
    }

    public static byte[] fromPdf(
        byte[] bytes) {
        try (var pdf = Loader.loadPDF(bytes); var target = new XMLSlideShow()) {
            int pages = pdf.getNumberOfPages();
            if (pages < 1 || pages > 10) {
                throw ApiException.badRequest("PDF to PowerPoint conversion supports 1 to 10 pages");
            }
            for (int index = 0; index < pages; index++) {
                var layout = ResumeTemplatePdfLayout.read(pdf, index);
                if (index == 0) {
                    target
                        .setPageSize(new Dimension((int) Math.ceil(layout.width()), (int) Math.ceil(layout.height())));
                }
                var slide = target.createSlide();
                double scale = Math.min(
                    target.getPageSize().getWidth() / layout.width(),
                    target.getPageSize().getHeight() / layout.height()
                );
                if (layout.png() != null) {
                    byte[] artwork = Base64.getDecoder().decode(layout.png().substring(layout.png().indexOf(',') + 1));
                    slide.createPicture(target.addPicture(artwork, PictureType.PNG))
                        .setAnchor(new Rectangle2D.Double(0, 0, layout.width() * scale, layout.height() * scale));
                }
                for (var line : layout.lines()) {
                    var box = slide.createTextBox();
                    box.setInsets(new org.apache.poi.sl.usermodel.Insets2D(0, 0, 0, 0));
                    box.setWordWrap(false);
                    box.setRotation(line.angle());
                    box.setAnchor(
                        new Rectangle2D.Double(
                            line.left() * scale,
                            line.top() * scale,
                            (line.width() + 4) * scale,
                            line.height() * 1.3 * scale
                        )
                    );
                    box.clearText();
                    var paragraph = box.addNewTextParagraph();
                    for (var styled : line.runs()) {
                        var run = paragraph.addNewTextRun();
                        run.setText(styled.text());
                        var color = COLOR.matcher(styled.style());
                        if (color.find()) {
                            run.setFontColor(Color.decode("#" + color.group(1)));
                        }
                        var size = SIZE.matcher(styled.style());
                        run.setFontSize((size.find() ? Double.parseDouble(size.group(1)) : line.height()) * scale);
                        run.setBold(styled.style().contains("font-weight:700;"));
                        run.setItalic(styled.style().contains("font-style:italic;"));
                        run.setFontFamily(
                            styled.style().startsWith("font-family:monospace;")
                                ? "Courier New"
                                : styled.style().startsWith("font-family:'Times New Roman'")
                                    ? "Times New Roman"
                                    : "Arial"
                        );
                    }
                }
            }
            return write(target);
        } catch (IOException error) {
            throw ApiException.badRequest("Could not convert PDF to PowerPoint");
        }
    }

    private static XMLSlideShow open(
        byte[] bytes) {
        if (bytes.length == 0 || bytes.length > ResumeFileExtractor.MAX_BYTES) {
            throw ApiException.badRequest("PowerPoint must be between 1 byte and 10 MB");
        }
        XMLSlideShow document = null;
        try {
            document = new XMLSlideShow(new ByteArrayInputStream(bytes));
            if (document.getSlides().isEmpty() || document.getSlides().size() > 50) {
                throw ApiException.badRequest("PowerPoint must contain 1 to 50 slides");
            }
            for (var part : document.getPackage().getParts()) {
                String type = part.getContentType();
                if (type.contains("macroEnabled") || type.contains("vbaProject")
                    || part.getPartName().getName().startsWith("/ppt/embeddings/")) {
                    throw ApiException.badRequest("PPTX macros and embedded objects are not accepted");
                }
                if (!part.isRelationshipPart()) {
                    for (var relationship : part.getRelationships()) {
                        if (relationship.getTargetMode() == TargetMode.EXTERNAL
                            && !relationship.getRelationshipType().endsWith("/hyperlink")) {
                            throw ApiException.badRequest("PPTX contains a linked external resource");
                        }
                    }
                }
            }
            return document;
        } catch (Exception error) {
            if (document != null) {
                try {
                    document.close();
                } catch (IOException closeError) {
                    error.addSuppressed(closeError);
                }
            }
            if (error instanceof ApiException failure) {
                throw failure;
            }
            throw ApiException.badRequest("Invalid PPTX file");
        }
    }

    private static Stream<XSLFTextParagraph> paragraphs(
        List<XSLFShape> shapes) {
        return shapes.stream().flatMap(shape -> switch (shape) {
            case XSLFTextShape text -> text.getTextParagraphs().stream();
            case XSLFGroupShape group -> paragraphs(group.getShapes());
            case XSLFTable table -> table.getRows().stream().flatMap(row -> row.getCells().stream())
                .flatMap(cell -> cell.getTextParagraphs().stream());
            default -> Stream.empty();
        });
    }

    private static byte[] write(
        XMLSlideShow document)
        throws IOException {
        var output = new ByteArrayOutputStream();
        document.write(output);
        if (output.size() > ResumeFileExtractor.MAX_BYTES) {
            throw new ApiException(413, "PowerPoint exceeds 10 MB");
        }
        return output.toByteArray();
    }
}
