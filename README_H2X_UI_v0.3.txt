H2X Reader UI v0.3 Patch

Mục tiêu V3:
- Giữ nguyên MuPDF renderer/JNI đang ổn định.
- Tối giản Home theo phản hồi thực tế trên Xiaomi 14T Pro.
- Bỏ hàng filter Tất cả / PDF / Yêu thích / Gần đây để tránh trùng bottom navigation.
- Hạ cụm header H2X + H2X Reader xuống thêm khoảng 12dp, tăng vùng chạm dễ thao tác hơn.
- Bottom navigation là nơi duy nhất chuyển Thư viện / Gần đây / Yêu thích / Cài đặt.
- Sắp xếp thư viện thật: Gần đây nhất / Tên A-Z / Dung lượng lớn nhất.
- List/Grid toggle hoạt động thật.
- Hiển thị dung lượng file PDF nếu Android cung cấp metadata.
- Long-press tài liệu: Favorite / Share / Open in another app / Remove from recent.
- Viewer giữ Fit Page / Fit Width / Go to Page / Presentation / Share / Open external.
- Viewer bổ sung chuyển cuộn ngang <-> cuộn dọc.
- Viewer bổ sung danh sách trang đã bookmark và nhảy trực tiếp đến bookmark.
- Search / TOC / bookmark / remember last page tiếp tục dùng luồng MuPDF hiện có.

Chưa đưa vào V3 để bảo toàn độ ổn định:
- Thumbnail renderer/cache thật (sẽ làm riêng sau khi benchmark V3).
- Annotation ghi trực tiếp vào PDF / Save / Save As (dành cho V4).

Cách áp dụng thủ công (khuyên dùng):
1. Giải nén patch.
2. Copy hai thư mục app và lib trong patch.
3. Paste đè vào E:\mupdf và chọn Replace files in destination.
4. Build:
   cd E:\mupdf
   .\gradlew.bat --stop
   .\gradlew.bat assembleDebug --no-daemon
5. Cài app-arm64-v8a-debug.apk lên Xiaomi 14T Pro.

Hoặc chạy apply_patch.ps1; script tạo backup tại E:\mupdf\_H2X_BACKUP_v0.3_<timestamp>.

Giữ nguyên các fix build đang dùng:
- APP_SHORT_COMMANDS := true
- org.gradle.jvmargs=-Xmx8192m -Dfile.encoding=UTF-8
