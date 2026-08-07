H2X Reader UI v0.3.2

Changes from v0.3.1:
- Viewer bottom bar: Mục lục / Thumbnail / Tìm kiếm / Chú thích / Thêm.
- Real progressive page thumbnail navigator rendered by MuPDF in background.
- Thumbnail rendering prioritizes current page and nearby pages.
- Tap a thumbnail to jump to that page.
- Presentation mode now starts in Fit Page, horizontal page navigation and keeps screen awake.
- In Presentation mode: Volume Down / Right / Space = next page; Volume Up / Left = previous page.
- Existing double-tap zoom, TOC, search, Fit Page/Fit Width, bookmarks, share and open-with are retained.
- MuPDF JNI/rendering core is not modified.

Install: copy app and lib folders over E:\mupdf, then build.
