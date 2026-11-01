// Two languages: Vietnamese (source text in the code) and English (this table).
// Vietnamese strings are the keys; tr() returns the English text when the language is "en".
export const LANGS = [
  ["vi", "Tiếng Việt"],
  ["en", "English"],
];

export function getLang() {
  try {
    const l = localStorage.getItem("h2x_lang");
    if (l === "vi" || l === "en") return l;
  } catch (e) {}
  return "vi";
}

export function setLang(l) {
  try {
    localStorage.setItem("h2x_lang", l);
  } catch (e) {}
}

const lang = getLang();
if (typeof document !== "undefined") document.documentElement.lang = lang;

const EN = {
  // library
  "Tài khoản": "Account",
  "Tìm tài liệu…": "Search documents…",
  "Tìm": "Search",
  "Tất cả": "All",
  "Gần đây": "Recent",
  "Yêu thích": "Favorites",
  "Sắp xếp": "Sort",
  "Dạng hiển thị": "View mode",
  "Thư viện": "Library",
  "Mở PDF": "Open PDF",
  "Tài khoản GHM": "GHM account",
  "Xóa danh sách gần đây": "Clear recent list",
  "Đã xóa danh sách gần đây": "Recent list cleared",
  "Mới mở gần nhất": "Recently opened",
  "Tên A → Z": "Name A → Z",
  "Dung lượng lớn → nhỏ": "Size, largest first",
  "Tài liệu": "Document",
  "Xóa khỏi thư viện": "Remove from library",
  "Không có tài liệu phù hợp": "No matching documents",
  "Chưa có tài liệu nào": "No documents yet",
  "Thử bộ lọc khác.": "Try another filter.",
  "Bấm “Mở PDF” hoặc kéo thả file PDF vào đây.": "Tap “Open PDF” or drop a PDF file here.",
  "Hôm nay": "Today",
  "Hôm qua": "Yesterday",
  "Tuần này": "This week",
  "Trước đó": "Earlier",
  // settings
  "Cài đặt": "Settings",
  "Ngôn ngữ": "Language",
  "Hiển thị thư viện": "Library view",
  "Danh sách": "List",
  "Lưới": "Grid",
  "Hiệu ứng chuyển trang khi trình chiếu": "Slide transition in presentation",
  "Trượt": "Slide",
  "Không": "None",
  "Trình chiếu": "Presentation",
  "Dữ liệu": "Data",
  "Giới thiệu": "About",
  "Xong": "Done",
  // main
  "Chỉ mở được file PDF": "Only PDF files can be opened",
  "Mật khẩu PDF": "PDF password",
  "Tài liệu có mật khẩu": "Password-protected document",
  "Mật khẩu chưa đúng. Thử lại.": "Wrong password. Try again.",
  "Nhập mật khẩu để mở file PDF này.": "Enter the password to open this PDF.",
  "Mở": "Open",
  "Hủy": "Cancel",
  "Không tìm thấy file này nữa": "This file can no longer be found",
  "Thả file PDF để mở": "Drop a PDF file to open it",
  // account / access
  "Bản nâng cao": "Advanced",
  "Đăng nhập": "Sign in",
  "Để sau": "Later",
  "Mật khẩu": "Password",
  "Đang đăng nhập…": "Signing in…",
  "Đã mở khóa bản nâng cao": "Advanced unlocked",
  "Phiên của bạn đã hết hạn. Đăng nhập lại để dùng bản nâng cao.": "Your session has expired. Sign in again to use Advanced.",
  "Đọc PDF không cần đăng nhập. Đăng nhập để dùng Chú thích và Chỉnh sửa (bản nâng cao).": "Reading PDFs needs no sign-in. Sign in to use Annotate and Edit (Advanced).",
  "Đóng": "Close",
  "Làm mới quyền": "Refresh access",
  "Đã gia hạn thêm 30 ngày": "Extended by 30 days",
  "Dùng được tới": "Valid until",
  "Kiểm tra lần cuối": "Last checked",
  "Tự gia hạn khi có mạng": "Renews itself when online",
  "Đăng xuất": "Sign out",
  "Đã đăng xuất": "Signed out",
  "Không kết nối được tới GHM. Kiểm tra mạng rồi thử lại.": "Can't reach GHM. Check your connection and try again.",
  "GHM trả về dữ liệu không hợp lệ. Thử lại sau.": "GHM returned invalid data. Try again later.",
  "Email hoặc mật khẩu không đúng, hoặc tài khoản này chưa có mật khẩu (đăng ký bằng Google).": "Wrong email or password, or this account has no password (registered with Google).",
  "Tài khoản bị khóa hoặc chưa được cấp quyền.": "The account is locked or has not been granted access.",
  "Thử quá nhiều lần. Đợi một lát rồi thử lại.": "Too many attempts. Wait a moment and try again.",
  "Đăng nhập Google không thành công. Thử lại, hoặc dùng email và mật khẩu GHM.": "Google sign-in failed. Try again, or use your GHM email and password.",
  "hoặc": "or",
  "Nhập email và mật khẩu.": "Enter your email and password.",
  "Tài khoản này chưa được cấp quyền dùng bản nâng cao của H2X Reader. Liên hệ quản trị GHM.": "This account has not been granted H2X Reader Advanced. Contact your GHM administrator.",
  "Chưa đăng nhập.": "Not signed in.",
  "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.": "Your session has expired. Please sign in again.",
  "Quyền Nâng cao của tài khoản này đã bị thu hồi.": "Advanced access for this account has been revoked.",
  // viewer
  "Đen": "Black", "Đỏ": "Red", "Cam": "Orange", "Vàng": "Yellow", "Xanh lá": "Green", "Xanh dương": "Blue", "Hồng": "Pink",
  "Bút": "Pen", "Tô sáng": "Highlight", "Gạch chân": "Underline", "Gạch ngang": "Strikethrough", "Ghi chú": "Note",
  "Ảnh": "Image", "Xoay trái": "Rotate left", "Xoay phải": "Rotate right", "Xóa trang": "Delete page",
  "Tìm trong tài liệu…": "Find in document…", "Tìm trong tài liệu": "Find in document",
  "Trước": "Previous", "Sau": "Next", "Quay lại": "Back",
  "Hoàn tác": "Undo", "Làm lại": "Redo", "Lưu PDF": "Save PDF", "Dấu trang": "Bookmarks",
  "Thu nhỏ": "Zoom out", "Phóng to": "Zoom in", "Thêm": "More",
  "Chú thích": "Annotate", "Chỉnh sửa": "Edit", "Mục lục": "Contents", "Trang": "Pages",
  "Không thấy": "Not found",
  "Trang chủ": "Home", "Xem": "View", "Vừa ngang": "Fit width", "Vừa trang": "Fit page",
  "Trang đầu": "First page", "Trang cuối": "Last page", "Trang trước": "Previous page", "Trang sau": "Next page",
  "Đăng nhập tài khoản GHM để dùng chức năng này.": "Sign in with your GHM account to use this feature.",
  "Chạm vào trang để đặt ảnh": "Tap the page to place the image",
  "Chọn một ảnh…": "Choose an image…",
  "Chọn ảnh khác": "Choose another image",
  "Độ dày": "Thickness", "Độ đậm": "Opacity", "Cỡ chữ": "Font size",
  "Không thể xóa trang duy nhất": "Can't delete the only page",
  "Chỉ dùng được ảnh PNG hoặc JPG": "Only PNG or JPG images are supported",
  "Nội dung ghi chú…": "Note text…",
  "Thêm ghi chú": "Add note",
  "Đã lưu bản PDF về máy": "PDF saved to your device",
  "Lưu bản PDF về máy": "Save PDF to device",
  "Vừa chiều ngang": "Fit width",
  "Tài liệu này không có mục lục.": "This document has no table of contents.",
  "(không tên)": "(untitled)",
  "Chưa có dấu trang. Bấm biểu tượng dấu trang ở thanh trên để đánh dấu trang đang xem.": "No bookmarks yet. Tap the bookmark icon in the top bar to bookmark the current page.",
  "Không thể xóa trang duy nhất.": "Can't delete the only page.",
};

const PATTERNS = [
  [/^Còn (\d+) ngày$/, "$1 days left"],
  [/^Hôm nay (.+)$/, "Today $1"],
  [/^1 tài liệu$/, "1 document"],
  [/^(\d+) tài liệu$/, "$1 documents"],
  [/^Đã thêm (\d+) tài liệu$/, "Added $1 documents"],
  [/^Xóa trang (\d+)$/, "Delete page $1"],
  [/^Trang (\d+)$/, "Page $1"],
  [/^Xóa trang (\d+) khỏi tài liệu\? Bạn có thể hoàn tác bằng nút ↶\.$/, "Delete page $1 from the document? You can undo it with the ↶ button."],
  [/^Đi tới trang \((.+)\)$/, "Go to page ($1)"],
  [/^GHM đang bận \(mã (\d+)\)\. Thử lại sau\.$/, "GHM is busy (code $1). Try again later."],
  [/^Không mở được file: (.*)$/, "Can't open the file: $1"],
  [/^Không thực hiện được: (.*)$/, "Couldn't do that: $1"],
  [/^Không lưu được: (.*)$/, "Couldn't save: $1"],
  [/^([●○] )(.+)$/, (m, a, b) => a + tr(b)],
  [/^“(.+)” là chức năng trong bản nâng cao\. Đăng nhập tài khoản GHM đã được cấp quyền để dùng\.$/, (m, f) => `“${tr(f)}” is an Advanced feature. Sign in with a GHM account that has been granted access.`],
];

export function tr(s) {
  if (lang !== "en" || typeof s !== "string" || !s) return s;
  const hit = EN[s];
  if (hit !== undefined) return hit;
  for (const [re, to] of PATTERNS) if (re.test(s)) return s.replace(re, to);
  return s;
}
