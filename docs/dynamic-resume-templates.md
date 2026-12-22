# Mẫu CV động

Flyway V56 thêm `css_content` (TEXT) và `placeholders` (JSONB) vào `resume_templates`. Các mẫu cũ dùng `data-cv-field` và `data-cv-section` tiếp tục sử dụng được. Với mẫu mới, vào **Mẫu CV → Tạo mẫu → Chỉnh HTML và CSS**, chọn trường từ **Chèn placeholder**, điền CSS và mở **Xem trước thực tế** trước khi lưu. Trạng thái **Active** quyết định mẫu có xuất hiện trong danh mục ứng viên hay không.

## API

Đường dẫn dưới đây dùng tiền tố `/api/v1`. API quản trị giữ quy tắc phân quyền mẫu CV hiện có. API xem CV đã lưu kiểm tra quyền sở hữu. API xem bản nháp kiểm tra mẫu đang hoạt động và quyền sử dụng theo gói.

| API | Chức năng |
| --- | --- |
| `GET /admin/resume-templates/placeholders` | Thư viện trường, kiểu, thuộc tính trong vòng lặp và trạng thái bắt buộc |
| `POST /admin/resume-templates/preview` | Dựng HTML từ `htmlContent`, `cssContent`, `language` và `structuredData` tùy chọn. Bỏ `structuredData` để dùng dữ liệu mẫu. Bước này không ghi dữ liệu. |
| `GET /admin/resume-templates`, `GET /admin/resume-templates/{id}` | Danh sách và chi tiết, gồm `html_content`, `css_content` và `placeholders` |
| `POST /admin/resume-templates`, `PUT /admin/resume-templates/{id}` | Tạo/cập nhật. Backend tự sinh metadata placeholder từ HTML. |
| `PATCH /admin/resume-templates/{id}/status` | Bật hoặc tắt bằng `{"active": true}` hoặc `{"active": false}` |
| `GET /resumes/templates`, `GET /resumes/templates/{id}` | Danh sách và chi tiết mẫu đang hoạt động |
| `POST /resumes/templates/{id}/preview` | Dựng bản nháp từ `{"language":"en","structuredData":{...}}`. Bỏ `structuredData` để dùng các trường hồ sơ được phép của chính ứng viên. |
| `POST /resumes`, `POST /resumes/build` | Tạo CV thủ công hoặc bằng AI với `template_id` đã chọn |
| `GET /resumes/{id}/preview` | Dựng HTML từ CV đã lưu của ứng viên |
| `GET /resumes/{id}/download` | Tải PDF theo luồng xuất CV hiện có sau khi xác nhận CV |
| `POST /guest/templates/{id}/preview` | Xem bản nháp gửi lên với phiên khách hợp lệ và mẫu được bật dùng thử |

Ví dụ body tạo mẫu:

```json
{
  "name": "Backend Developer",
  "careerPath": "Software Engineering",
  "description": "CV một cột",
  "language": "en",
  "trialEnabled": true,
  "active": true,
  "htmlContent": "<main><h1>{{fullName}}</h1><p>{{email}}</p><p>{{professionalSummary}}</p><ul>{{#each skills}}<li>{{this}}</li>{{/each}}</ul><section>{{#each experiences}}<h2>{{position}}</h2><p>{{company}} — {{description}}</p>{{/each}}</section></main>",
  "cssContent": "main { font-family: sans-serif; } h1 { color: #17233b; }"
}
```

Các API xem trước trả JSON có `html` là tài liệu đã dựng và `placeholders` là mảng metadata, ví dụ:

```json
{
  "id": "fullName",
  "name": "Full name",
  "type": "TEXT",
  "required": true
}
```

## Cú pháp

- Trường đơn gồm `fullName`, `email`, `phone`, `address`, `dateOfBirth` và `professionalSummary`. Vị trí họ tên là bắt buộc. Giá trị tùy chọn thiếu được hiển thị rỗng.
- Mảng gồm `skills`, `experiences`, `education`, `projects`, `certifications` và `languages`. Dùng `{{#each key}}` và `{{/each}}` trong cùng một phần tử HTML. `skills` dùng `{{this}}`. Các mảng còn lại dùng tên thuộc tính từ thư viện, ví dụ `{{company}}` hoặc `{{this.company}}`.
- Trình dựng hỗ trợ tập con cú pháp Handlebars. Placeholder đặt trong nội dung chữ ở `body`. Vòng lặp lồng nhau, helper, truy cập đối tượng tùy ý và chèn HTML thô đều bị từ chối.
- Giới hạn CSS riêng là 50.000 ký tự và tổng HTML/CSS là 200.000 ký tự. CSS dùng bộ kiểm tra hiện có, chặn tải tài nguyên bên ngoài. Preview và PDF escape dữ liệu nhập từ CV.
