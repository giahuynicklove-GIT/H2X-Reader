# H2X Reader Web (Android)

App Android mỏng bọc bản web H2X Reader (https://h2x-reader-web.vercel.app).
Khác với cài từ Chrome: app này hiện trong danh sách **"Mở bằng…"** của Zalo, nên bấm file PDF trong Zalo là mở thẳng H2X Reader.

- Dự án này **độc lập** với app cũ (`app/`, `lib/`, `jni/`). applicationId: `com.h2xstudio.reader.web`, tên hiển thị: "H2X Reader Web". Cài song song với app cũ được.
- Giao diện và tính năng lấy từ bản web (luôn là bản mới nhất; lần mở đầu cần mạng, sau đó chạy offline).
- Phần cầu nối phía web: `web/src/android.js`. Phần Android: `app/src/main/java/com/h2xstudio/reader/web/MainActivity.java`.

## Build APK (Android Studio)

1. Cài Android Studio (miễn phí).
2. `File > Open`, chọn thư mục `android-web`. Chờ Gradle sync xong (lần đầu tải khá lâu). Nếu Studio hỏi cập nhật Gradle/AGP thì chọn đồng ý.
3. Menu `Build > Build Bundle(s) / APK(s) > Build APK(s)`.
4. Bấm "locate" khi hiện thông báo, hoặc mở `app/build/outputs/apk/debug/app-debug.apk`.
5. Chép file `app-debug.apk` sang điện thoại, mở lên và cài (cho phép "Cài ứng dụng không rõ nguồn").

Dòng lệnh (nếu đã có Android SDK): `./gradlew assembleDebug`.

## Dùng

- Lần đầu bấm PDF trong Zalo: chọn **H2X Reader Web**, rồi **Luôn** (hoặc "Luôn dùng") để mặc định.
- File lưu/xuất ra nằm ở `Tải xuống/H2X Reader`.
- Thư viện tài liệu của app này tách riêng với app cũ và với bản Chrome.

## Hạn chế đã biết

- Đăng nhập Google trong khung WebView có thể bị Google chặn; dùng đăng nhập bằng email/mật khẩu.
- In (Print) chưa hỗ trợ; dùng "Chia sẻ" hoặc lưu file rồi in từ app khác.
- APK debug chỉ để dùng cá nhân. Đưa lên Google Play cần khóa ký chính thức (làm sau).
