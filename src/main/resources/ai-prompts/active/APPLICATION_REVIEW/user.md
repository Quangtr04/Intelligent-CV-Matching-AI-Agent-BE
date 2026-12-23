Trả về DUY NHẤT một đối tượng JSON có đúng một trường "answer" (kiểu chuỗi), theo response_schema của backend:

{"answer": "<chuỗi JSON kết quả đánh giá>"}

Giá trị của "answer" là kết quả đánh giá viết dưới dạng chuỗi JSON (đã escape dấu ngoặc kép), có cấu trúc:
{
  "overall_assessment": "Nhận xét tổng quan ngắn gọn về điểm mạnh và điểm cần sửa",
  "evaluations": [
    {
      "criterion": "WORDING | SPELLING_GRAMMAR | APPLICATION_REASON | PERSONAL_SKILLS | THANK_YOU | CONTACT_INFORMATION",
      "status": "PASS | PARTIAL | FAIL | NOT_APPLICABLE",
      "reason": "Giải thích ngắn gọn lý do chấm mức này",
      "evidence": "Trích dẫn đúng đoạn trong thư (nếu có)",
      "suggestion": "Gợi ý chỉnh sửa cụ thể"
    }
  ],
  "improvements": [
    {
      "title": "Tiêu đề điểm cần cải thiện",
      "original_text": "Câu hoặc cụm từ gốc trong bản nháp",
      "problem": "Vấn đề của đoạn này",
      "suggestion": "Hướng chỉnh sửa",
      "replacement": "Câu gợi ý thay thế (chỉ dựa trên thông tin có sẵn)"
    }
  ]
}

Quy tắc bắt buộc:
1. Không đặt overall_assessment, evaluations hay improvements ở cấp ngoài cùng; chúng chỉ nằm trong chuỗi "answer". Backend sẽ từ chối nếu thiếu trường "answer".
2. Đánh giá đủ 6 tiêu chí, mỗi tiêu chí một lần.
3. Nếu thư còn chỗ trống mẫu như [Họ tên], [Số điện thoại], [Tên công ty]..., vẫn đánh giá bình thường: chỉ ra từng chỗ trống cần điền (thường là FAIL hoặc PARTIAL ở CONTACT_INFORMATION và PERSONAL_SKILLS) và không tự bịa nội dung để điền vào.
4. evidence và original_text phải chép nguyên văn từ thư.
5. Không trả về Markdown code fence hay chữ nào ngoài đối tượng JSON.
