H2X Reader UI v0.2 Patch

Mục tiêu:
- Giữ nguyên MuPDF renderer/JNI đang chạy ổn.
- Polish giao diện dark + orange theo mockup đã chốt.
- Logo H2X trên Home luôn rõ trên nền đen.
- Filter/nav có trạng thái active đúng.
- Recent/Favorites hoạt động ổn định hơn, kể cả PDF mở trực tiếp từ ứng dụng khác.
- Long-press tài liệu: Favorite / Remove from recent.
- Menu Home: Open PDF / Clear recents / About.
- Viewer More:
  + Fit Page
  + Fit Width
  + Go to page
  + Presentation mode fullscreen
  + Share PDF
  + Open in another app
- Presentation mode ẩn system bars + toolbar, chạm để thoát.
- Không thay đổi MuPDF core, JNI, Application.mk hay gradle heap config.

Cách áp dụng:
1. Giải nén patch.
2. Chạy apply_patch.ps1.
3. Build tại E:\mupdf:
   .\gradlew.bat --stop
   .\gradlew.bat assembleDebug --no-daemon
4. Cài app-arm64-v8a-debug.apk.

Lưu ý:
- Patch sẽ tạo backup tại E:\mupdf\_H2X_BACKUP_v0.2_<timestamp>
- Giữ nguyên:
  APP_SHORT_COMMANDS := true
  org.gradle.jvmargs=-Xmx8192m -Dfile.encoding=UTF-8
