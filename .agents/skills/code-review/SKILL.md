---
name: code-review
description: Review code, diff hoặc luồng nghiệp vụ trong repo mini_app theo Hexagonal, style hiện có và tài liệu thiết kế của chủ repo. Dùng khi người dùng yêu cầu review, tìm bug, kiểm tra concurrency, transaction hoặc saga; không tự chuyển yêu cầu review thành sửa code.
---

# Code review cho mini_app

Review bằng tiếng Việt, ưu tiên lỗi có tác động thực tế và bằng chứng trong code. Mục tiêu là tìm lỗi correctness, regression và khoảng trống thiết kế; không chỉ xác nhận code giống một pattern.

## Phạm vi và nền repo

- Đọc `AGENTS.md` áp dụng cho các file được review. Giữ đủ 5 quy tắc: Hexagonal; đọc style trước khi code; tận dụng thư viện/file có sẵn; tham khảo thư mục sách khi gặp thiết kế khó; clean code.
- Nếu người dùng chỉ định file, review file đó cùng caller, port, adapter, schema và test cần thiết để hiểu hành vi. Không mở rộng thành audit toàn repo nếu không cần.
- Nếu người dùng không chỉ định phạm vi, xem `git status --short`, diff staged/unstaged và các file mới chưa track. Nêu rõ phạm vi đã chọn. Không tự chọn base branch hoặc commit để so sánh khi chưa có căn cứ.
- Đọc implementation tương tự và dependency trong `build.gradle` trước khi đề xuất abstraction, thư viện hoặc framework mới. Chỉ rõ thành phần có thể tái sử dụng.
- Review không tự sửa source, commit hoặc thay đổi dữ liệu. Nếu người dùng đã yêu cầu sửa cùng với review thì thực hiện trong phạm vi đó, không hỏi lại quyền đã được cấp.

## Dùng sách có bằng chứng

Nguồn local ưu tiên:

- Thư mục: `D:/Taixuong/books1/books_outline`.
- Outline chính: [Microservices Patterns — Chris Richardson](D:/Taixuong/books1/books_outline/_z_legacy/Microservices.Patterns.Examples.Chris.Richardson_outline.md).
- Mapping chuyên biệt cho stock/reservation: [inventory_reservation_mapping.md](D:/Taixuong/books1/books_outline/TEMPS/inventory_reservation_mapping.md).
- Sách gốc được outline trỏ tới: `D:/Taixuong/books1/books/_z_legacy/Microservices.Patterns.Examples.Chris.Richardson.pdf` (outline dùng đường dẫn WSL `/mnt/d/...`). Kiểm tra file tồn tại trước khi đọc hoặc dẫn nguồn.

Khi gặp vấn đề khó về system design hoặc low-level design, tìm mục phù hợp trong thư mục sách; đọc phần liên quan thay vì chỉ liệt kê tên sách. Dùng outline để định vị, không coi mục lục là nội dung chương. Nếu cần xác minh lập luận của tác giả, đọc phần tương ứng trong sách gốc khi truy cập được. Không suy ra nội dung hoặc số trang trích dẫn từ trí nhớ.

Các mục định tuyến từ outline Microservices Patterns:

| Chủ đề review | Mục cần tìm |
| --- | --- |
| Ranh giới service, ownership dữ liệu, API | 1.4.3; 2.2; 5.2 |
| HTTP timeout, partial failure | 3.2.3; 3.4 |
| Message trùng, ordering, ghi DB và gửi message | 3.3.5–3.3.8 |
| Saga, compensation, orchestration/choreography | 4.1–4.2 |
| Race giữa các saga, thiếu isolation | 4.3 |
| Order saga | 4.4 |
| Aggregate, domain logic, domain event | 5.1–5.3 |
| Event sourcing hoặc consumer idempotency | 6.1.3; 6.1.6, chỉ khi phù hợp |
| Kiểm thử microservices | Chương 9–10 |

Trong kết quả, phân biệt rõ: **đã đọc outline**, **đã đọc nội dung sách**, **nhận định từ code**. Khi dùng sách để hỗ trợ một finding, ghi mục đã đọc và liên hệ cụ thể với file/method. Nếu nguồn thiếu hoặc không truy cập được, nói rõ; tiếp tục phần review có thể xác minh từ repo. Không nói “theo sách” cho một giải pháp tự thiết kế, và không ép repo áp dụng pattern chỉ vì sách có đề cập.

## Cách kiểm tra

Theo dõi đường đi thực tế: inbound adapter → use case → domain/outbound port → adapter → DB hoặc service khác. Kiểm tra cả đường lỗi và recovery, không chỉ happy path.

Chọn các kiểm tra liên quan đến thay đổi:

- **Hexagonal:** domain có phụ thuộc transport/persistence không; application có gọi concrete client hoặc dùng DTO của adapter không; port có thể hiện đúng nhu cầu nghiệp vụ không. Phân biệt vi phạm mới với nợ kỹ thuật đã tồn tại.
- **Invariant:** ai sở hữu stock, quota, giá và trạng thái; điều kiện nào phải luôn đúng; mọi writer có tuân thủ cùng giao thức bảo vệ invariant không.
- **Transaction/concurrency:** ranh giới transaction thực tế, isolation, thứ tự khóa, điều kiện `UPDATE`, unique/check constraint, affected-row count và rollback. Với PostgreSQL, kiểm tra việc xử lý lỗi unique có đọc tiếp trong transaction đã abort hay không.
- **Idempotency:** khóa có bền vững qua retry/restart không; cùng khóa khác payload xử lý ra sao; có race giữa lookup và insert không; replay trả kết quả hay tiếp tục công việc còn dang dở.
- **Saga/remote call:** xét crash trước/sau local commit, remote commit nhưng mất response, message trùng hoặc đảo thứ tự, compensation thất bại và retry. Timeout là kết quả chưa biết, không mặc nhiên là thất bại nghiệp vụ.
- **Expiry/reservation:** xác định thời điểm bắt đầu deadline, nguồn thời gian, trạng thái được phép hết hạn và tác động hoàn quota/kho. Kiểm tra race giữa expiry, payment, cancel và response muộn; phân biệt expiry trước dispatch với deadline thanh toán. Không coi xóa key TTL là hoàn tất nghiệp vụ. Nêu cách xử lý reservation bị giữ vô hạn nếu có.
- **Reactive:** kiểm tra thời điểm subscribe/commit/unlock, cancellation, blocking I/O trên event loop và transaction context. Không giả định một aspect đồng bộ bao trùm quá trình chạy `Mono` chỉ vì method có annotation.
- **Recovery/vận hành:** trạng thái và retry có lưu bền vững không; worker nhiều instance có an toàn không; bounded batch/backoff, starvation, index và khả năng đối soát khi dependency ngừng hoạt động.
- **API và dữ liệu:** compatibility, validation, giá do server hay client quyết định, identity/authorization, migration và xử lý tiền tràn số. Nêu rõ giả định dev nếu kết luận phụ thuộc vào nó.
- **Clean code:** ưu tiên tên và trách nhiệm rõ ràng, ít trùng lặp, mức abstraction phù hợp. Tách góp ý style khỏi lỗi hành vi; không yêu cầu refactor rộng chỉ để đồng nhất hình thức.

Với lỗi nghi ngờ, viết ra một chuỗi sự kiện hoặc input cụ thể có thể gây lỗi, rồi đối chiếu code/schema/test. Không báo lỗi giả định nếu guard hiện có đã loại trừ tình huống đó. Thiếu một feature chỉ là finding khi trái với yêu cầu hoặc phá invariant; nếu là giới hạn MVP đã thống nhất, ghi là giới hạn.

## Kiểm chứng

- Chạy test hoặc reproduction phù hợp nếu môi trường cho phép; dùng DB thật cho kết luận về lock, isolation và unique constraint. Mock test không chứng minh SQL an toàn khi chạy đồng thời.
- Không coi build thành công hoặc test bị skip là bằng chứng tính đúng của nghiệp vụ.
- Không chạy bài kiểm thử gây thay đổi dữ liệu thật chỉ để review. Ưu tiên fixture, database/container test cô lập.
- Ghi chính xác kiểm tra đã chạy, kết quả và phần chưa kiểm chứng. Sau khi các kiểm tra phù hợp đã qua, chỉ mở rộng khi có thay đổi, failure hoặc nghi vấn chưa giải quyết.

## Trả kết quả

Đưa findings lên trước, theo mức độ ảnh hưởng:

- `P0`: sự cố nghiêm trọng đang xảy ra hoặc cần chặn ngay, có bằng chứng.
- `P1`: lỗi nghiêm trọng cần sửa sớm, ví dụ sai tiền, mất dữ liệu hoặc phá invariant quan trọng.
- `P2`: lỗi correctness/reliability có điều kiện kích hoạt cụ thể.
- `P3`: cải thiện nhỏ, không chặn triển khai; không trộn với lỗi nghiêm trọng.

Mỗi finding có: mức độ và tiêu đề ngắn; link file kèm dòng; tình huống kích hoạt; hậu quả; hướng sửa tối thiểu. Gắn nguồn sách ở finding liên quan nếu thực sự đã dùng. Tránh khẳng định chắc chắn khi chưa xác minh giả định quyết định.

Sau findings, nêu ngắn gọn giả định/câu hỏi còn mở, kiểm thử đã chạy và giới hạn kiểm chứng. Nếu không tìm thấy lỗi, nói rõ “Chưa phát hiện lỗi trong phạm vi đã kiểm tra”, không khẳng định toàn hệ thống an toàn. Chỉ nêu đề xuất kiến trúc khi nó giải quyết một vấn đề cụ thể đã chỉ ra.
