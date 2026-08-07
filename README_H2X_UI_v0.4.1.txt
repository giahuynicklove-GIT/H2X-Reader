H2X Reader v0.4.1
==================
Refinement requested after real-device annotation testing.

Changes:
1. Removed intrusive annotation-mode toast/warning.
2. Pressing "Chú thích" now opens a top annotation toolbar:
   Vẽ tay / Tô sáng / Gạch dưới / Gạch ngang / Ghi chú / Màu / Undo / Redo / Thoát chú thích.
3. One finger annotates; two fingers remain available for pinch zoom + pan while annotation mode is active.
4. Reader UI text is Vietnamese-first. English UI can be added later as a separate locale.
5. The old back arrow is replaced by a visible "Thoát" button.
   If PDF changes exist, exiting shows:
   - Lưu
   - Lưu thành...
   - Không lưu
6. Leaving annotation mode asks whether to keep or discard edits from that annotation session.
7. Tapping a page thumbnail now jumps to that page AND immediately closes the thumbnail dialog.
8. Thumbnail label changed to "Trang".

Notes:
- "Lưu" attempts to write back to the original Android URI. If Android does not grant write access,
  H2X Reader automatically falls back to "Lưu thành...".
- Save As continues to create an annotated PDF with embedded MuPDF annotations.

Install:
Copy app + lib over E:\mupdf and replace files, then build:
.\gradlew.bat assembleDebug --no-daemon
