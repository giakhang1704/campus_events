# Hủy sự kiện và hạn thay đổi 6 giờ — 07/12/2026

## Quy tắc

- Organizer sở hữu được sửa hoặc hủy sự kiện khi `now <= starts_at - 6 hours`. Áp dụng cả bản nháp và đã công bố; sự kiện đã hủy không được sửa hoặc công bố lại.
- Khi sửa giờ, phải kiểm tra cả giờ bắt đầu cũ lẫn mới. Không được dời giờ để vượt qua hạn khóa. Các điều kiện thời gian, version và chống trùng lịch vẫn giữ nguyên.
- Student được hủy REGISTERED hoặc WAITLISTED chậm nhất 6 giờ trước starts_at. Đúng mốc 6 giờ được phép; trễ hơn bị chặn. Đăng ký mới và đôn chờ vẫn theo cửa sổ đăng ký/đôn hiện có; vì vậy người vừa đăng ký trong 6 giờ cuối cũng không được hủy.
- Giờ backend/database quyết định. Frontend cập nhật trạng thái nút mỗi giây để hỗ trợ người dùng, không thay thế kiểm tra backend.

## API

`POST /api/events/{id}/cancel` — ORGANIZER sở hữu, cần cookie session và CSRF.

```json
{"version": 2}
```

Trả EventResponse với `status: CANCELLED` và version mới. Gọi lại sự kiện đã hủy trả trạng thái hiện tại, không gửi email hoặc ghi lịch sử trùng.

| Mã lỗi | Ý nghĩa |
| --- | --- |
| 401 | Chưa đăng nhập |
| 403 | Sai role hoặc CSRF |
| 404 EVENT_NOT_FOUND | Không có sự kiện trong phạm vi quản lý |
| 409 VERSION_CONFLICT | Sự kiện đã thay đổi |
| 409 EVENT_CHANGE_CLOSED | Quá hạn sửa/hủy hoặc giờ bắt đầu mới nằm trong 6 giờ cuối |
| 409 EVENT_CANCELLED | Sửa/công bố sự kiện đã hủy |
| 409 CANCELLATION_CLOSED | Student đã quá hạn hủy đăng ký |

## Khi Organizer hủy

Trong một transaction dưới khóa lịch chung và khóa sự kiện:

1. Kiểm tra quyền, version và hạn 6 giờ.
2. Chuyển sự kiện sang CANCELLED, tăng version, đóng phiên QR đang mở.
3. Chuyển mọi REGISTERED/WAITLISTED sang CANCELLED, tăng version, ghi registration_history với actor là Organizer. Không đôn FIFO.
4. Ghi EVENT_CANCELLED vào email_outbox cho từng người vừa được hủy.

Nếu ghi outbox lỗi, toàn bộ thay đổi rollback. Gửi email thật thực hiện sau commit qua dispatcher/Brevo khi MAIL_ENABLED=true. Email xác nhận cũ bị loại khi version đăng ký không còn phù hợp.

Không xóa sự kiện, đăng ký hoặc bằng chứng điểm danh cũ. Sự kiện đã công bố rồi hủy vẫn xem được ở đường dẫn chi tiết, với thông báo đã hủy và không có thao tác đăng ký/điểm danh; không còn xuất hiện trong danh sách sự kiện công bố. Bản nháp đã hủy không bị lộ qua API chi tiết công khai. Lịch đã hủy không chặn đăng ký sự kiện khác. Không có chức năng khôi phục sự kiện đã hủy.

## Migration và kiểm thử

Flyway V5 bổ sung trạng thái CANCELLED và loại email EVENT_CANCELLED bằng cách cập nhật CHECK constraints. Không reset database hoặc chỉnh migration cũ. Backup database trước khi cập nhật môi trường có dữ liệu cần giữ.

```powershell
mvn -f backend/pom.xml -Ppostgres-it test
npm run build --prefix frontend
powershell -NoProfile -File ./scripts/test-i3-student-attendance.ps1
```

Các ca bao gồm biên đúng 6 giờ/trễ 1 nano giây, ownership/version, chặn chỉnh giờ để vượt hạn, hủy hàng loạt và thông báo đúng version, lặp lệnh không trùng email, rollback và đăng ký đồng thời với hủy. Browser kiểm tra hộp xác nhận, các nút theo hạn, trạng thái sự kiện đã hủy của Student và phản hồi từ backend.

Các fixture kiểm tra QR/attendance cũ có trạng thái điểm danh rồi hủy gần giờ bắt đầu không còn là luồng người dùng hợp lệ. Test I3 xác nhận API từ chối thao tác đó, rồi dùng SQL trong database test riêng để dựng dữ liệu lịch sử phục vụ kiểm tra reset/exclusion và stale confirmation. Không thực hiện SQL fixture lên production.

Kết quả local 07/12/2026: full backend/PostgreSQL đạt 81 tests; sau khi thêm kiểm tra HTTP thật cho API hủy, chạy lại ScheduleConflictIT đạt 14 tests. NativeSystemCheck đạt HTTP I3/QR/CSV và backup/restore. Angular production build và bộ browser contracts (bao gồm hủy sự kiện/mốc 6 giờ) đạt. Log nằm trong backend/cancellation-*.log và frontend/.angular/cancellation-*.log (Git ignore). Không thao tác dữ liệu production trong quá trình kiểm thử.
