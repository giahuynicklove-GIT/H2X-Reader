H2X Reader v0.4 — Annotation
================================
Base: v0.3.2.

Adds real MuPDF-backed PDF annotations:
- Freehand ink
- Drag highlight
- Drag underline
- Drag strikethrough
- Sticky note
- Annotation colors
- Undo / Redo using MuPDF PDF journal
- Save As to a new PDF via Android file picker

Important:
- While an annotation tool is active, page pan/zoom is temporarily captured by the tool.
  Choose “Xong / quay lại đọc” to return to normal navigation.
- Highlight/underline/strikethrough in v0.4 use a dragged rectangular region.
  Text-selection-aware markup is planned for a later refinement.
- Save As creates a new annotated PDF; it does not overwrite the source URI.

Install:
Copy app + lib over E:\mupdf and replace files.
Build:
.\gradlew.bat assembleDebug --no-daemon

Recommended test:
1. Vẽ tay
2. Highlight
3. Sticky note
4. Undo / Redo
5. Save As
6. Open the saved PDF in another reader to verify annotations are embedded.
