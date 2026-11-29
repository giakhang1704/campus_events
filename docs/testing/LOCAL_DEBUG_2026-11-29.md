# Rà soát local — 29/11/2026

Nhánh: `test/local-debug`, xuất phát từ `main` tại `13c81af`. QR giữ nguyên cửa sổ mở trước sự kiện tối đa 30 phút. Chưa push, merge hoặc triển khai các thay đổi này lên cloud.

## Các case và commit

| Case | Thay đổi | Commit |
| --- | --- | --- |
| PFIEV | Bỏ khỏi danh mục chọn và kiểm tra dữ liệu mới | `0314304` |
| Tất cả khoa | Đồng bộ checkbox tổng/từng khoa; bỏ chọn hết báo lỗi, không vô tình lưu thành mọi khoa | `f9acc7d` |
| Năm học | Chỉ 1–4 ở form/API/database; dữ liệu cũ >4 chuyển về 4, gộp giới hạn sự kiện trùng năm 4 | `0ea8431` |
| Thời gian | Kiểm tra giờ hiện tại ở frontend/backend; mở đăng ký nháp trong quá khứ chuyển thành hiện tại | `019988a` |
| Nhập giờ | Nhập bàn phím HH:mm, gợi ý giờ, kiểm tra giờ/phút hợp lệ | `631950e` |
| CSV | Tổng quan một lần rồi danh sách sinh viên; bỏ technical fields, giữ BOM/escape/chống công thức | `dcf5408` |
| Khóa tài khoản | Bỏ nút, editor và xác nhận khóa/mở khóa khỏi trang Admin | `ffb819e` |
| Tràn chữ | Wrap chữ dài trong nội dung và bảng; sửa tên tài khoản/header, tên đơn vị và bộ chọn sự kiện | `066bb08` |

## Quy tắc dữ liệu

- Flyway V3 xóa dòng PFIEV chưa được tham chiếu. Nếu đã có hồ sơ hoặc sự kiện cũ tham chiếu, giữ ID lịch sử để không mất dữ liệu; PFIEV không còn là lựa chọn hợp lệ cho dữ liệu mới. Không tự chuyển sinh viên sang khoa khác.
- V4 chuyển năm học cũ >4 về 4, gộp các giới hạn sự kiện về năm 4 và tăng version của dữ liệu bị đổi. CHECK constraint chặn giá trị ngoài 1–4.
- Nháp mới/lưu lại/công bố: mở đăng ký cũ được chuyển về thời điểm backend xử lý. Các mốc còn lại phải không ở quá khứ và vẫn thỏa mở < đóng ≤ bắt đầu < kết thúc. Nếu đóng cũng đã qua, người dùng phải sửa trước khi lưu.
- Sự kiện đã công bố: sửa tên/mô tả/sức chứa không bắt đổi các mốc quá khứ đang giữ nguyên; mốc thời gian mới thay đổi không được ở quá khứ.
- Backend quản lý trạng thái tài khoản, thu hồi phiên và bảo vệ Admin vẫn được giữ. Trang Admin không còn thao tác khóa/mở khóa; tài khoản cũ có trạng thái LOCKED vẫn hiển thị/lọc được.
- CSV gồm phần Tổng quan sự kiện, dòng trống, tiêu đề Danh sách sinh viên và dữ liệu. Sự kiện rỗng không tạo dòng sinh viên giả. Lượt hủy không xuất thời gian/phương thức PRESENT cũ.
- Form một dòng dùng cơ chế cuộn nội dung của input; bảng rộng có vùng cuộn riêng, không làm toàn trang giãn ngang. Nội dung mô tả/tên/địa điểm xuống dòng, không cắt chữ.

## Kiểm chứng

- Angular production build: đạt.
- `mvn -f backend/pom.xml -Ppostgres-it test`: **66 tests đạt**, không lỗi; gồm validation, service, migration PostgreSQL và HTTP I1.
- `NativeSystemCheck`: đạt trên PostgreSQL 17.6 riêng; HTTP I3, version/concurrency, rollback, CSV UTF-8/formula, 2.000 dòng, giới hạn 10.001 dòng, seed danh mục và backup/restore. Không gửi email thật.
- Browser dùng Angular thật với API contract fixtures: luồng điểm danh, startup chậm, phân trang, chọn khoa, năm 1–4, nhập giờ không hợp lệ và bỏ nút khóa Admin. Kiểm tra chuỗi 300 ký tự liên tiếp trên 9 màn ở 1440px và 390px.
- Chưa thao tác database production hoặc test trực tiếp trên bản deploy. Kiểm thử browser báo cáo với Docker có script riêng; lượt này đã kiểm thử CSV qua backend HTTP/PostgreSQL thật.

Log local (Git ignore): `backend/local-debug-backend.log`, `backend/local-debug-native.log`, `frontend/.angular/local-debug-build.log`, `frontend/.angular/local-debug-ui.log`, `frontend/.angular/local-debug-overflow.log`.

## Chạy lại từ thư mục gốc repo

```powershell
npm ci --prefix frontend
npm ci --prefix scripts/smoke
npm run build --prefix frontend
mvn -f backend/pom.xml -Ppostgres-it test
powershell -NoProfile -File ./scripts/test-i3-student-attendance.ps1
```

Browser runner dùng Edge, port 14206 và API fixtures, không cần Docker/database. Chạy HTTP I3/backup bằng native PostgreSQL cần bộ client PostgreSQL 17+ (psql, pg_dump, pg_restore) và các DLL tương ứng:

```powershell
$env:POSTGRES_CLIENT_BIN = (Resolve-Path ./backend/target/pg-client).Path
Push-Location ./backend
try { mvn -Ppostgres-it -Dtest=NativeSystemCheck test } finally { Pop-Location }
```

Đường dẫn client ở ví dụ chỉ dùng được nếu đã có client tools trong thư mục đó; có thể trỏ tới thư mục bin PostgreSQL 17+ khác. Không trỏ biến test vào Neon thật. Mọi database của native runner đều được tạo tách biệt.

Khi chạy backend phiên bản này với database cũ, Flyway tự áp dụng V3/V4. Nên sao lưu trước khi cập nhật môi trường có dữ liệu cần giữ; không chạy lại baseline và không dùng `down -v`.
