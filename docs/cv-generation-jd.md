# Tạo CV bằng AI theo mô tả công việc

Trang **CV của tôi → Tạo CV bằng AI theo JD** mở cùng trình chỉnh sửa và bản xem trước dùng cho CV thủ công. Người dùng cũng có thể bắt đầu từ trang chi tiết một việc làm.

## Thành phần được tái sử dụng

- `ResumeService` và `POST /api/v1/resumes/build` là luồng backend tạo CV AI có sẵn. Đường dẫn AI trên web trước đây chuyển về bộ chọn mẫu thủ công. API cũ vẫn hoạt động.
- Luồng mới dùng chung `AiService`, quota và mã tác vụ `CV_BUILD` khi tạo nội dung, kho mẫu `resume_templates`, kiểm tra quyền dùng mẫu, trình phân tích yêu cầu `JobRequirementExtractor` và bộ trích xuất PDF/DOCX `ResumeFileExtractor`.
- CV tạo xong dùng bảng `resumes`, bộ chỉnh sửa, API xác nhận và chức năng xuất PDF hiện có. Trang web gọi cùng một API tạo nội dung cho cả hai nguồn JD.

## Luồng sử dụng

1. Chọn việc làm có sẵn hoặc dán JD. Có thể tải PDF/DOCX tối đa 10 MB để trích xuất văn bản rồi sửa trước khi phân tích. Hệ thống lưu văn bản JD đã duyệt của phiên. Tệp dùng để trích xuất và không được lưu.
2. Backend lấy nội dung hiện tại của việc làm hoặc JD đã duyệt, kiểm tra độ dài tối đa 30.000 ký tự và dùng AI phân tích yêu cầu. Dữ liệu yêu cầu hợp lệ hiện có của việc làm được tận dụng. Bản phân tích của cùng ứng viên được dùng lại khi nội dung, mẫu ứng viên có quyền dùng và cấu hình phân tích vẫn khớp.
3. Backend lọc mẫu đang hoạt động theo ngôn ngữ, quyền gói và các vùng HTML có thể điền dữ liệu CV. AI dùng ngành nghề và phần nội dung được hỗ trợ để xếp hạng tối đa ba mẫu. Ứng viên xem trước và chọn một mẫu quản trị đã tạo sẵn.
4. Vị trí ứng tuyển được điền từ JD. Nhập kinh nghiệm, học vấn, kỹ năng, dự án, chứng chỉ, giải thưởng và ngoại ngữ cho CV mới. Họ tên, ngày sinh, số điện thoại và email lấy từ hồ sơ cá nhân.
5. AI viết phần Giới thiệu bản thân bằng ngôn ngữ CV đã chọn và sắp xếp các mục theo JD. AI chỉ dùng dữ kiện ứng viên đã nhập. Backend kiểm tra chỉ số trước khi đưa các mục vào mẫu CV.
6. Bản tạo ra ở trạng thái cần xem lại. Có thể sửa, tạo lại trên cùng bản nháp, xác nhận và tải PDF qua luồng CV hiện có.

## Cơ sở dữ liệu

[V55](../src/main/resources/db/migration/V55__resume_generation_sessions.sql) thêm bảng `resume_generation_sessions` lưu chủ sở hữu, loại nguồn, việc làm tham chiếu, văn bản JD, ngôn ngữ, phân tích JSON, mẫu đã chọn và CV đã tạo. Khóa ngoại tham chiếu `users`, `market_job_posts`, `resume_templates` và `resumes`. Ràng buộc nguồn yêu cầu mã việc làm chỉ với nguồn `EXISTING_JOB`. Mỗi CV chỉ gắn với một phiên. Chỉ mục theo chủ sở hữu và khóa phân tích hỗ trợ dùng lại kết quả.

## API

Các yêu cầu dưới đây dùng token của ứng viên. Đường dẫn gốc là `/api/v1/resumes/generation`.

| Phương thức | Đường dẫn | Yêu cầu và kết quả |
| --- | --- | --- |
| POST | `/extract` | Multipart `file`, trả về `{"filename":"job.pdf","jd_text":"..."}` |
| POST | `/` | Phân tích và tạo phiên. Truyền `jobId` hoặc `jdText` và `language` |
| GET | `/{id}` | Trả về JD, phân tích, danh sách mẫu đã xếp hạng, mẫu đã chọn và mã CV nếu đã tạo |
| PUT | `/{id}/template` | `{"templateId":"<uuid>"}`, trả về phiên cập nhật |
| GET | `/{id}/candidate` | Thông tin liên hệ từ hồ sơ cá nhân, `missing_fields` và `missing_identity` |
| POST | `/{id}/generate` | Các trường `title`, `structured_data` và tùy chọn `regenerate`. Trả về CV hiện có ở trạng thái `REVIEW_REQUIRED` |

Ví dụ hai cách tạo phiên

```json
{"jobId":"30000000-0000-4000-8000-000000000001","language":"vi"}
```

```json
{"jdText":"Junior Backend Developer. Thiết kế REST API. Yêu cầu Java và SQL.","language":"vi"}
```

Ví dụ phần chính của phản hồi

```json
{
  "id": "<session uuid>",
  "source_type": "CUSTOM_JD",
  "job_id": null,
  "language": "vi",
  "analysis": {
    "job_title": "Backend Developer",
    "job_level": "Junior",
    "required_skills": ["Java", "SQL"],
    "preferred_skills": [],
    "template_ids": ["<template uuid>"]
  },
  "templates": [{"id": "<template uuid>", "name": "Backend", "html_content": "..."}],
  "template_id": null,
  "resume_id": null
}
```

Ví dụ tạo nội dung sau khi chọn mẫu

```json
{
  "title": "CV Backend",
  "structured_data": {
    "summary": "Đã xây dựng API cho đồ án quản lý thư viện.",
    "position": "Backend Developer",
    "skills": [{"name": "Java"}]
  }
}
```

Sau khi chỉnh sửa bản nháp, dùng `PATCH /api/v1/resumes/{resumeId}`, sau đó `POST /api/v1/resumes/{resumeId}/confirm`. Tải PDF qua `GET /api/v1/resumes/{resumeId}/download`.

## Tệp triển khai và giới hạn

- Backend mới: `ResumeGenerationController.java`, `ResumeGenerationService.java`, `ResumeGenerationRepository.java`, `ResumeGenerationData.java`, migration `V55` và hai prompt `CV_JD_ANALYSIS.txt`, `CV_JD_FACT_ORDER.txt`.
- Backend cập nhật: `ResumeService.java`, `ResumeIdentity.java`, `AiService.java`, `AiFeatureCatalog.java`, `AiResponseData.java`.
- Frontend: `AiResumeGenerationPage.tsx` mới. Các tệp cập nhật gồm `ResumeBuilderPage.tsx`, `ResumesPage.tsx`, `JobDetailsPage.tsx`, `candidateService.ts` và `router.tsx`.
- Kho mẫu hiện không có cờ ATS hay cấp bậc riêng. Hệ thống kiểm tra các vùng HTML cần thiết và dùng ngành nghề, mô tả cùng các mục hỗ trợ để xếp hạng. Đây là kiểm tra cấu trúc mẫu.
- Bản tạo AI dùng cách sắp xếp và trích chọn câu đã nhập để ngăn dữ kiện tự sinh. Người dùng có thể biên tập câu chữ trong trình chỉnh sửa. Văn bản scan cần cấu hình OCR của backend.

## Kiểm thử

Bộ kiểm thử PostgreSQL trong Docker bao gồm việc làm có sẵn, JD dán, tệp PDF và DOCX thật, JD rỗng, tệp sai định dạng hoặc bị hỏng, kết quả AI không hợp lệ, thiếu mẫu, hồ sơ chưa đủ thông tin, dữ kiện AI ngoài dữ liệu đã xác nhận, quyền truy cập phiên, dùng lại kết quả phân tích và API tạo CV cũ.

Kiểm thử Chrome chạy trên stack Docker riêng với nhà cung cấp AI mô phỏng. Kịch bản đi từ JD dán qua phân tích, chọn mẫu, điền sẵn CV, tạo lại, chỉnh sửa và xác nhận đến tải PDF thật từ backend.
