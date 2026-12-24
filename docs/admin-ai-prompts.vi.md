# Prompt AI để cấu hình trong trang Admin

Chọn đúng mã tính năng trong trang cấu hình AI. Sao chép nội dung tệp vào ô **User prompt template**, giữ trường **System prompt** theo vai trò mong muốn, rồi lưu và kích hoạt phiên bản.

Các mẫu dưới đây chứa hướng dẫn nghiệp vụ trước đây được viết trong Java. Chúng cũng là mẫu mặc định khi tính năng chưa có phiên bản prompt được kích hoạt. Nếu tính năng đang dùng một phiên bản cũ, hãy sao chép nội dung cần giữ vào phiên bản mới trước khi kích hoạt.

- [APPLICATION_EMAIL](../src/main/resources/ai-prompts/APPLICATION_EMAIL.md)
- [ASSESSMENT_GENERATE](../src/main/resources/ai-prompts/ASSESSMENT_GENERATE.md)
- [CAREER_CHAT](../src/main/resources/ai-prompts/CAREER_CHAT.md)
- [CV_AI_SUPPORT](../src/main/resources/ai-prompts/CV_AI_SUPPORT.md)
- [CV_ANALYZE](../src/main/resources/ai-prompts/CV_ANALYZE.md)
- [CV_PROFILE_ALIGNMENT](../src/main/resources/ai-prompts/CV_PROFILE_ALIGNMENT.md)
- [JOB_ATS](../src/main/resources/ai-prompts/JOB_ATS.md)
- [JOB_MATCH_RERANK](../src/main/resources/ai-prompts/JOB_MATCH_RERANK.md)
- [JOB_REQUIREMENT_EVIDENCE](../src/main/resources/ai-prompts/JOB_REQUIREMENT_EVIDENCE.md)
- [ROADMAP_GENERATE](../src/main/resources/ai-prompts/ROADMAP_GENERATE.md)

Backend gửi nội dung CV, JD và các dữ liệu khác theo từng yêu cầu. Backend quản lý schema đầu ra, ngôn ngữ và việc kiểm tra kết quả.

Với `ASSESSMENT_GENERATE`, chỉnh số câu trong cấu hình model **ASSESSMENT**. Nếu prompt đang hoạt động có ghi cứng số câu hoặc số câu từng phần, thay bằng hướng dẫn dùng số câu từ cấu hình.

## Prompt dùng chung cho cả nhóm

Prompt đang dùng của 15 tính năng nằm trong `src/main/resources/ai-prompts/active/<MÃ_TÍNH_NĂNG>/`:

- `name.txt`: tên phiên bản hiển thị trong Admin.
- `system.md`: nội dung ô **System prompt**.
- `user.md`: nội dung ô **User prompt template**.

Khi BE khởi động, migration `SharedAiPromptMigration` so prompt đang kích hoạt của từng tính năng với các tệp này. Nếu nội dung khác, BE thêm một phiên bản mới và kích hoạt nó. Các phiên bản cũ, kể cả prompt từng người tự sửa trong Admin, vẫn còn và khôi phục được. Nếu nội dung giống nhau thì không thêm gì.

Muốn cả nhóm dùng prompt mới, sửa tệp `.md` tương ứng, commit và đẩy lên repo. Mỗi người chỉ cần pull về rồi khởi động lại BE. Prompt chỉ sửa trong Admin thì chỉ có trên máy người đó.

Để thêm một tính năng mới vào danh sách này, tạo thư mục cùng ba tệp trên và thêm mã tính năng vào `SharedAiPromptMigration.FEATURES`.
