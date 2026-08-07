package com.artifex.mupdf.viewer;

import com.artifex.mupdf.fitz.Cookie;
import com.artifex.mupdf.fitz.DisplayList;
import com.artifex.mupdf.fitz.Document;
import com.artifex.mupdf.fitz.Link;
import com.artifex.mupdf.fitz.Matrix;
import com.artifex.mupdf.fitz.Outline;
import com.artifex.mupdf.fitz.Page;
import com.artifex.mupdf.fitz.PDFAnnotation;
import com.artifex.mupdf.fitz.PDFDocument;
import com.artifex.mupdf.fitz.PDFPage;
import com.artifex.mupdf.fitz.Point;
import com.artifex.mupdf.fitz.Quad;
import com.artifex.mupdf.fitz.Rect;
import com.artifex.mupdf.fitz.RectI;
import com.artifex.mupdf.fitz.SeekableInputStream;
import com.artifex.mupdf.fitz.android.AndroidDrawDevice;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PointF;
import android.util.Log;

import java.util.ArrayList;

public class MuPDFCore
{
	private final String APP = "MuPDF";

	private final int MAXIMUM_OUTLINE_ITEMS = 1000;
	private final int MAXIMUM_OUTLINE_DEPTH = 4;

	private int resolution;
	private Document doc;
	private Outline[] outline;
	private int pageCount = -1;
	private boolean reflowable = false;
	private int currentPage;
	private Page page;
	private float pageWidth;
	private float pageHeight;
	private DisplayList displayList;

	/* Default to "A Format" pocket book size. */
	private int layoutW = 312;
	private int layoutH = 504;
	private int layoutEM = 10;

	private boolean outlineTruncated;

	private MuPDFCore(Document doc) {
		this.doc = doc;
		doc.layout(layoutW, layoutH, layoutEM);
		pageCount = doc.countPages();
		reflowable = doc.isReflowable();
		resolution = 160;
		currentPage = -1;
	}

	public MuPDFCore(byte buffer[], String magic) {
		this(Document.openDocument(buffer, magic));
	}

	public MuPDFCore(SeekableInputStream stm, String magic) {
		this(Document.openDocument(stm, magic));
	}

	public String getTitle() {
		return doc.getMetaData(Document.META_INFO_TITLE);
	}

	public int countPages() {
		return pageCount;
	}

	public boolean isReflowable() {
		return reflowable;
	}

	public synchronized int layout(int oldPage, int w, int h, int em) {
		if (w != layoutW || h != layoutH || em != layoutEM) {
			System.out.println("LAYOUT: " + w + "," + h);
			layoutW = w;
			layoutH = h;
			layoutEM = em;
			long mark = doc.makeBookmark(doc.locationFromPageNumber(oldPage));
			doc.layout(layoutW, layoutH, layoutEM);
			currentPage = -1;
			pageCount = doc.countPages();
			outline = null;
			try {
				outline = doc.loadOutline();
			} catch (Exception ex) {
				/* ignore error */
			}
			return doc.pageNumberFromLocation(doc.findBookmark(mark));
		}
		return oldPage;
	}

	private synchronized void gotoPage(int pageNum) {
		/* TODO: page cache */
		if (pageNum > pageCount-1)
			pageNum = pageCount-1;
		else if (pageNum < 0)
			pageNum = 0;
		if (pageNum != currentPage) {
			if (page != null)
				page.destroy();
			page = null;
			if (displayList != null)
				displayList.destroy();
			displayList = null;
			page = null;
			pageWidth = 0;
			pageHeight = 0;
			currentPage = -1;

			if (doc != null) {
				page = doc.loadPage(pageNum);
				Rect b = page.getBounds();
				pageWidth = b.x1 - b.x0;
				pageHeight = b.y1 - b.y0;
			}

			currentPage = pageNum;
		}
	}

	public synchronized PointF getPageSize(int pageNum) {
		gotoPage(pageNum);
		return new PointF(pageWidth, pageHeight);
	}

	public synchronized void onDestroy() {
		if (displayList != null)
			displayList.destroy();
		displayList = null;
		if (page != null)
			page.destroy();
		page = null;
		if (doc != null)
			doc.destroy();
		doc = null;
	}

	public synchronized void drawPage(Bitmap bm, int pageNum,
			int pageW, int pageH,
			int patchX, int patchY,
			int patchW, int patchH,
			Cookie cookie) {
		gotoPage(pageNum);

		if (displayList == null && page != null)
			try {
				displayList = page.toDisplayList();
			} catch (Exception ex) {
				displayList = null;
			}

		if (displayList == null || page == null)
			return;

		float zoom = resolution / 72;
		Matrix ctm = new Matrix(zoom, zoom);
		RectI bbox = new RectI(page.getBounds().transform(ctm));
		float xscale = (float)pageW / (float)(bbox.x1-bbox.x0);
		float yscale = (float)pageH / (float)(bbox.y1-bbox.y0);
		ctm.scale(xscale, yscale);

		AndroidDrawDevice dev = new AndroidDrawDevice(bm, patchX, patchY);
		try {
			displayList.run(dev, ctm, cookie);
			dev.close();
		} finally {
			dev.destroy();
		}
	}

	public synchronized void updatePage(Bitmap bm, int pageNum,
			int pageW, int pageH,
			int patchX, int patchY,
			int patchW, int patchH,
			Cookie cookie) {
		drawPage(bm, pageNum, pageW, pageH, patchX, patchY, patchW, patchH, cookie);
	}

	public synchronized Link[] getPageLinks(int pageNum) {
		gotoPage(pageNum);
		return page != null ? page.getLinks() : null;
	}

	public synchronized int resolveLink(Link link) {
		return doc.pageNumberFromLocation(doc.resolveLink(link));
	}

	public synchronized Quad[][] searchPage(int pageNum, String text) {
		gotoPage(pageNum);
		return page.search(text);
	}

	public synchronized boolean hasOutline() {
		if (outline == null) {
			try {
				outline = doc.loadOutline();
			} catch (Exception ex) {
				/* ignore error */
			}
		}
		return outline != null;
	}

	private void flattenOutlineNodes(ArrayList<OutlineActivity.Item> result, Outline list[], String indent, int depth) {
		for (Outline node : list) {
			if (node.title != null) {
				int page = doc.pageNumberFromLocation(doc.resolveLink(node));
				if (result.size() >= MAXIMUM_OUTLINE_ITEMS)
					outlineTruncated = true;
				else
					result.add(new OutlineActivity.Item(indent + node.title, page));
			}
			if (node.down != null)
			{
				if (depth >= MAXIMUM_OUTLINE_DEPTH || result.size() >= MAXIMUM_OUTLINE_ITEMS)
					outlineTruncated = true;
				else
					flattenOutlineNodes(result, node.down, indent + "    ", depth + 1);
			}
		}
	}

	public synchronized ArrayList<OutlineActivity.Item> getOutline() {
		outlineTruncated = false;
		ArrayList<OutlineActivity.Item> result = new ArrayList<OutlineActivity.Item>();
		flattenOutlineNodes(result, outline, "", 0);
		return result;
	}

	public synchronized boolean wasOutlineTruncated() {
		return outlineTruncated;
	}


	/* H2X Reader v0.4: MuPDF-backed PDF annotation bridge. */
	private PDFDocument h2xPdf() {
		if (doc == null || !doc.isPDF()) return null;
		return doc.asPDF();
	}

	public synchronized boolean h2xCanAnnotate() {
		try { return doc != null && doc.isPDF() && doc.hasPermission(Document.PERMISSION_ANNOTATE); }
		catch (Exception e) { return false; }
	}

	public synchronized void h2xEnableJournal() {
		try {
			PDFDocument pdf = h2xPdf();
			if (pdf != null) pdf.enableJournal();
		} catch (Exception e) { Log.w(APP, "Unable to enable PDF journal", e); }
	}

	private void h2xBegin(PDFDocument pdf, String name) { try { pdf.beginOperation(name); } catch (Exception ignored) {} }
	private void h2xEnd(PDFDocument pdf) { try { pdf.endOperation(); } catch (Exception ignored) {} }
	private void h2xAbandon(PDFDocument pdf) { try { pdf.abandonOperation(); } catch (Exception ignored) {} }

	private void h2xInvalidatePageCache(int pageNum) {
		if (pageNum == currentPage) {
			if (displayList != null) displayList.destroy();
			displayList = null;
			if (page != null) page.destroy();
			page = null;
			currentPage = -1;
		}
	}

	public synchronized boolean h2xAddInk(int pageNum, PointF[] points, float[] color, float width) {
		PDFDocument pdf = h2xPdf();
		if (pdf == null || points == null || points.length < 2) return false;
		PDFPage p = null;
		try {
			h2xBegin(pdf, "H2X Draw");
			p = (PDFPage)pdf.loadPage(pageNum);
			PDFAnnotation a = p.createAnnotation(PDFAnnotation.TYPE_INK);
			Point[] stroke = new Point[points.length];
			for (int i=0;i<points.length;i++) stroke[i] = new Point(points[i].x, points[i].y);
			a.addInkList(stroke);
			a.setColor(color != null ? color : new float[]{1.0f,0.42f,0.0f});
			a.setBorderWidth(Math.max(0.5f, width));
			a.setOpacity(0.95f);
			a.update();
			p.update();
			h2xEnd(pdf);
			h2xInvalidatePageCache(pageNum);
			return true;
		} catch (Exception e) {
			h2xAbandon(pdf);
			Log.e(APP, "Unable to add ink annotation", e);
			return false;
		} finally { if (p != null) p.destroy(); }
	}

	public synchronized boolean h2xAddMarkup(int pageNum, PointF a, PointF b, int type, float[] color) {
		PDFDocument pdf = h2xPdf();
		if (pdf == null || a == null || b == null) return false;
		PDFPage p = null;
		try {
			h2xBegin(pdf, "H2X Markup");
			p = (PDFPage)pdf.loadPage(pageNum);
			float x0=Math.min(a.x,b.x), y0=Math.min(a.y,b.y), x1=Math.max(a.x,b.x), y1=Math.max(a.y,b.y);
			if (Math.abs(x1-x0)<2 || Math.abs(y1-y0)<2) { h2xAbandon(pdf); return false; }
			PDFAnnotation annot = p.createAnnotation(type);
			annot.setQuadPoints(new Quad[]{new Quad(new Rect(x0,y0,x1,y1))});
			annot.setColor(color != null ? color : new float[]{1.0f,0.85f,0.15f});
			annot.setOpacity(type == PDFAnnotation.TYPE_HIGHLIGHT ? 0.42f : 0.95f);
			annot.update();
			p.update();
			h2xEnd(pdf);
			h2xInvalidatePageCache(pageNum);
			return true;
		} catch (Exception e) {
			h2xAbandon(pdf);
			Log.e(APP, "Unable to add markup annotation", e);
			return false;
		} finally { if (p != null) p.destroy(); }
	}

	public synchronized boolean h2xAddTextNote(int pageNum, PointF at, String text) {
		PDFDocument pdf = h2xPdf();
		if (pdf == null || at == null || text == null || text.trim().length()==0) return false;
		PDFPage p = null;
		try {
			h2xBegin(pdf, "H2X Note");
			p = (PDFPage)pdf.loadPage(pageNum);
			PDFAnnotation annot = p.createAnnotation(PDFAnnotation.TYPE_TEXT);
			annot.setRect(new Rect(at.x, at.y, at.x+26, at.y+26));
			annot.setContents(text.trim());
			annot.setColor(new float[]{1.0f,0.72f,0.10f});
			annot.setOpacity(1.0f);
			annot.update();
			p.update();
			h2xEnd(pdf);
			h2xInvalidatePageCache(pageNum);
			return true;
		} catch (Exception e) {
			h2xAbandon(pdf);
			Log.e(APP, "Unable to add note annotation", e);
			return false;
		} finally { if (p != null) p.destroy(); }
	}


	public synchronized boolean h2xAddFreeText(int pageNum, PointF at, String text, String fontName, float fontSize, float[] color) {
		PDFDocument pdf = h2xPdf();
		if (pdf == null || at == null || text == null || text.trim().length()==0) return false;
		PDFPage p = null;
		try {
			h2xBegin(pdf, "H2X Free Text");
			p = (PDFPage)pdf.loadPage(pageNum);
			PDFAnnotation annot = p.createAnnotation(PDFAnnotation.TYPE_FREE_TEXT);
			float w = Math.max(160f, Math.min(340f, text.length()*fontSize*0.65f));
			float h = Math.max(60f, fontSize*3.5f);
			annot.setRect(new Rect(at.x, at.y, at.x+w, at.y+h));
			annot.setContents(text.trim());
			annot.setDefaultAppearance(fontName == null ? "Helvetica" : fontName, fontSize, color != null ? color : new float[]{1f,1f,1f});
			annot.setColor(new float[]{1.0f,0.42f,0.0f});
			annot.setOpacity(1.0f);
			annot.update();
			p.update();
			h2xEnd(pdf);
			h2xInvalidatePageCache(pageNum);
			return true;
		} catch (Exception e) {
			h2xAbandon(pdf);
			Log.e(APP, "Unable to add free text annotation", e);
			return false;
		} finally { if (p != null) p.destroy(); }
	}

	public synchronized boolean h2xUndo() {
		try {
			PDFDocument pdf=h2xPdf(); if (pdf==null || !pdf.canUndo()) return false;
			pdf.undo(); currentPage=-1; if(displayList!=null){displayList.destroy();displayList=null;} return true;
		} catch(Exception e){ Log.e(APP,"Undo failed",e); return false; }
	}
	public synchronized boolean h2xRedo() {
		try {
			PDFDocument pdf=h2xPdf(); if (pdf==null || !pdf.canRedo()) return false;
			pdf.redo(); currentPage=-1; if(displayList!=null){displayList.destroy();displayList=null;} return true;
		} catch(Exception e){ Log.e(APP,"Redo failed",e); return false; }
	}
	public synchronized boolean h2xHasUnsavedChanges() {
		try { PDFDocument pdf=h2xPdf(); return pdf!=null && pdf.hasUnsavedChanges(); }
		catch(Exception e){ return false; }
	}
	public synchronized boolean h2xSaveToFile(String filename) {
		try {
			PDFDocument pdf=h2xPdf(); if(pdf==null) return false;
			pdf.save(filename,"garbage=deduplicate,compress,appearance=yes");
			return true;
		} catch(Exception e){ Log.e(APP,"Save failed",e); return false; }
	}

	public synchronized boolean needsPassword() {
		return doc.needsPassword();
	}

	public synchronized boolean authenticatePassword(String password) {
		boolean authenticated = doc.authenticatePassword(password);
		pageCount = doc.countPages();
		reflowable = doc.isReflowable();
		return authenticated;
	}
}
