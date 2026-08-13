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
import com.artifex.mupdf.fitz.PDFWidget;
import com.artifex.mupdf.fitz.Point;
import com.artifex.mupdf.fitz.Quad;
import com.artifex.mupdf.fitz.Rect;
import com.artifex.mupdf.fitz.RectI;
import com.artifex.mupdf.fitz.SeekableInputStream;
import com.artifex.mupdf.fitz.StructuredText;
import com.artifex.mupdf.fitz.StructuredTextWalker;
import com.artifex.mupdf.fitz.Image;
import com.artifex.mupdf.fitz.Font;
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

	private void h2xInvalidateAllPageCache() {
		if (displayList != null) { try { displayList.destroy(); } catch (Throwable ignored) {} }
		displayList = null;
		if (page != null) { try { page.destroy(); } catch (Throwable ignored) {} }
		page = null; currentPage = -1;
	}

	private void h2xRefreshPageCount() {
		try { pageCount = doc == null ? 0 : doc.countPages(); } catch (Throwable ignored) {}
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

	public synchronized boolean h2xAddMarkup(int pageNum, PointF a, PointF b, int type, float[] color, float opacity, float borderWidth) {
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
			annot.setOpacity(Math.max(0.10f, Math.min(1.0f, opacity)));
			if (type != PDFAnnotation.TYPE_HIGHLIGHT) annot.setBorderWidth(Math.max(0.5f, borderWidth));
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


	private String h2xBaseFont(String fontName){
		String f=fontName==null?"Helvetica":fontName;
		if(f.startsWith("Times")||"TiRo".equals(f)||f.startsWith("Ti"))return "Times-Roman";
		if(f.startsWith("Courier")||"Cour".equals(f)||f.startsWith("Co"))return "Courier";
		return "Helvetica";
	}
	private String h2xDaFontAlias(String fontName){
		String b=h2xBaseFont(fontName);
		if("Times-Roman".equals(b))return "TiRo";
		if("Courier".equals(b))return "Cour";
		return "Helv";
	}
	private boolean h2xFontBold(String fontName){return fontName!=null&&fontName.contains("Bold");}
	private boolean h2xFontItalic(String fontName){return fontName!=null&&(fontName.contains("Italic")||fontName.contains("Oblique"));}
	private String h2xHtmlEscape(String v){
		if(v==null)return "";
		return v.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("\n","<br/>");
	}
	private String h2xCssColor(float[] c){
		float[] q=c==null?new float[]{1f,1f,1f}:c;
		int r=Math.max(0,Math.min(255,Math.round(q[0]*255f))),g=Math.max(0,Math.min(255,Math.round(q[1]*255f))),b=Math.max(0,Math.min(255,Math.round(q[2]*255f)));
		return String.format(java.util.Locale.US,"#%02X%02X%02X",r,g,b);
	}
	private String h2xCssFontFamily(String fontName){
		String b=h2xBaseFont(fontName);
		if("Times-Roman".equals(b))return "Times New Roman";
		if("Courier".equals(b))return "Courier";
		return "Helvetica";
	}
	private void h2xApplyFreeTextAppearance(PDFAnnotation annot,String text,String fontName,float fontSize,float[] color,Rect rect){
		if(annot==null)return;
		float size=Math.max(6f,fontSize);
		annot.setDefaultAppearance(h2xDaFontAlias(fontName),size,color!=null?color:new float[]{1f,1f,1f});
		try{
			// Do not gate this on hasRichContents(): for a newly created FreeText it can
			// legitimately return false before rich content is assigned. Calling the setters
			// directly is what makes Bold/Italic take effect on the real PDF annotation.
			float boxH=rect==null?size*3.5f:Math.max(size*1.2f,rect.y1-rect.y0);
			float lineH=size*1.25f; int lines=Math.max(1,(text==null||text.length()==0)?1:text.split("\n",-1).length);
			float padTop=Math.max(0f,(boxH-lines*lineH)*0.5f);
			String weight=h2xFontBold(fontName)?"bold":"normal";
			String style=h2xFontItalic(fontName)?"italic":"normal";
			String defaults="font-family:"+h2xCssFontFamily(fontName)+";font-size:"+size+"pt;color:"+h2xCssColor(color)+";font-weight:"+weight+";font-style:"+style+";";
			String rich="<body><p style=\"margin:0;padding-top:"+String.format(java.util.Locale.US,"%.1f",padTop)+"pt;font-family:"+h2xCssFontFamily(fontName)+";font-size:"+size+"pt;color:"+h2xCssColor(color)+";font-weight:"+weight+";font-style:"+style+";\">"+h2xHtmlEscape(text)+"</p></body>";
			annot.getClass().getMethod("setRichDefaults",String.class).invoke(annot,defaults);
			annot.getClass().getMethod("setRichContents",String.class,String.class).invoke(annot,text==null?"":text,rich);
		}catch(Throwable richError){
			Log.w(APP,"Rich FreeText style unavailable; default appearance kept",richError);
		}
	}

	private String h2xEncodeFreeTextStyle(String fontName,float fontSize,float[] textColor,float[] backgroundColor,int alignment){
		String tc=h2xColorToken(textColor), bg=backgroundColor==null?"none":h2xColorToken(backgroundColor);
		return "H2XFT|font="+(fontName==null?"Helvetica":fontName)+"|size="+fontSize+"|tc="+tc+"|bg="+bg+"|align="+Math.max(0,Math.min(2,alignment));
	}
	private String h2xColorToken(float[] c){if(c==null||c.length<3)return "none";return c[0]+","+c[1]+","+c[2];}
	private float[] h2xParseColor(String v,float[] fallback){
		try{if(v==null||"none".equals(v))return null;String[] a=v.split(",");if(a.length<3)return fallback;return new float[]{Float.parseFloat(a[0]),Float.parseFloat(a[1]),Float.parseFloat(a[2])};}catch(Exception e){return fallback;}
	}
	private H2XFreeTextInfo h2xInfoFromAnnotation(int index,PDFAnnotation a){
		Rect r=a.getRect(); String font="Helvetica"; float size=14f; float[] tc=new float[]{1f,1f,1f}; float[] bg=null; int align=0;
		try{align=a.hasQuadding()?Math.max(0,Math.min(2,a.getQuadding())):0;}catch(Exception ignored){}
		try{float[] c=a.getColor();if(c!=null&&c.length>=3)bg=new float[]{c[0],c[1],c[2]};}catch(Exception ignored){}
		try{
			String subject=a.hasSubject()?a.getSubject():null;
			if(subject!=null&&subject.startsWith("H2XFT|"))for(String part:subject.substring(6).split("\\|")){
				int eq=part.indexOf('=');if(eq<=0)continue;String k=part.substring(0,eq),v=part.substring(eq+1);
				if("font".equals(k))font=v;else if("size".equals(k))size=Float.parseFloat(v);else if("tc".equals(k)){float[] q=h2xParseColor(v,tc);if(q!=null)tc=q;}else if("bg".equals(k))bg=h2xParseColor(v,bg);else if("align".equals(k))align=Math.max(0,Math.min(2,Integer.parseInt(v)));
			}
		}catch(Exception ignored){}
		boolean bold=font.contains("Bold"),italic=font.contains("Italic")||font.contains("Oblique");String base=h2xBaseFont(font);
		boolean callout=false; Point calloutTarget=null;
		try{String subject=a.hasSubject()?a.getSubject():null;callout=subject!=null&&subject.contains("|callout=1");}catch(Exception ignored){}
		if(callout)try{Point[] line=a.getCalloutLine();if(line!=null&&line.length>0)calloutTarget=line[0];}catch(Throwable ignored){}
		return new H2XFreeTextInfo(index,new Rect(r.x0,r.y0,r.x1,r.y1),a.getContents(),base,size,tc,bg,align,bold,italic,callout,calloutTarget);
	}

	public synchronized boolean h2xAddFreeText(int pageNum, PointF at, String text, String fontName, float fontSize, float[] color, float[] backgroundColor, int alignment) {
		PDFDocument pdf = h2xPdf();
		if (pdf == null || at == null || text == null || text.trim().length()==0) return false;
		PDFPage p = null;
		try {
			h2xBegin(pdf, "H2X Free Text"); p = (PDFPage)pdf.loadPage(pageNum); PDFAnnotation annot = p.createAnnotation(PDFAnnotation.TYPE_FREE_TEXT);
			float w = Math.max(160f, Math.min(340f, text.length()*fontSize*0.65f)); float h = Math.max(60f, fontSize*3.5f);
			annot.setRect(new Rect(at.x, at.y, at.x+w, at.y+h)); annot.setContents(text.trim());
			h2xApplyFreeTextAppearance(annot,text,fontName,fontSize,color,annot.getRect());
			annot.setColor(backgroundColor==null?new float[]{}:backgroundColor); annot.setQuadding(Math.max(0,Math.min(2,alignment))); annot.setSubject(h2xEncodeFreeTextStyle(fontName,fontSize,color,backgroundColor,alignment)); annot.setOpacity(1.0f);
			annot.update(); p.update(); h2xEnd(pdf); h2xInvalidatePageCache(pageNum); return true;
		} catch (Exception e) { h2xAbandon(pdf); Log.e(APP, "Unable to add free text annotation", e); return false; }
		finally { if (p != null) p.destroy(); }
	}
	public synchronized boolean h2xAddFreeText(int pageNum, PointF at, String text, String fontName, float fontSize, float[] color){return h2xAddFreeText(pageNum,at,text,fontName,fontSize,color,null,0);}

	public synchronized boolean h2xAddFreeTextCallout(int pageNum, PointF target, PointF boxPoint, String text, String fontName, float fontSize, float[] color, float[] backgroundColor, int alignment) {
		PDFDocument pdf=h2xPdf();
		if(pdf==null||target==null||boxPoint==null||text==null||text.trim().length()==0)return false;
		PDFPage p=null;
		try{
			h2xBegin(pdf,"H2X Free Text Callout");p=(PDFPage)pdf.loadPage(pageNum);PDFAnnotation annot=p.createAnnotation(PDFAnnotation.TYPE_FREE_TEXT);
			float w=Math.max(150f,Math.min(320f,text.length()*Math.max(8f,fontSize)*0.62f));float h=Math.max(58f,Math.max(8f,fontSize)*3.4f);
			float x0=boxPoint.x,y0=boxPoint.y-h*.5f;Rect box=new Rect(x0,y0,x0+w,y0+h);annot.setRect(box);annot.setContents(text.trim());
			h2xApplyFreeTextAppearance(annot,text.trim(),fontName,fontSize,color,box);annot.setColor(backgroundColor==null?new float[]{}:backgroundColor);annot.setQuadding(Math.max(0,Math.min(2,alignment)));
			annot.setSubject(h2xEncodeFreeTextStyle(fontName,fontSize,color,backgroundColor,alignment)+"|callout=1");annot.setOpacity(1.0f);
			try{annot.setIntent(PDFAnnotation.IT_FREETEXT_CALLOUT);}catch(Throwable ignored){}
			Point edge=new Point(x0,Math.max(y0,Math.min(y0+h,target.y)));
			try{annot.setCalloutLine(new Point[]{new Point(target.x,target.y),edge});annot.setCalloutStyle(PDFAnnotation.LINE_ENDING_OPEN_ARROW);}catch(Throwable ignored){}
			annot.update();p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;
		}catch(Exception e){h2xAbandon(pdf);Log.e(APP,"FreeText callout add failed",e);return false;}finally{if(p!=null)p.destroy();}
	}

	public static class H2XFreeTextInfo {
		public final int index; public final Rect rect; public final String contents; public final String baseFont; public final float fontSize; public final float[] textColor; public final float[] backgroundColor; public final int alignment; public final boolean bold,italic,callout; public final Point calloutTarget;
		H2XFreeTextInfo(int index,Rect rect,String contents,String baseFont,float fontSize,float[] textColor,float[] backgroundColor,int alignment,boolean bold,boolean italic,boolean callout,Point calloutTarget){this.index=index;this.rect=rect;this.contents=contents==null?"":contents;this.baseFont=baseFont;this.fontSize=fontSize;this.textColor=textColor==null?new float[]{1f,1f,1f}:textColor;this.backgroundColor=backgroundColor;this.alignment=alignment;this.bold=bold;this.italic=italic;this.callout=callout;this.calloutTarget=calloutTarget;}
	}

	public synchronized H2XFreeTextInfo h2xFindFreeTextAt(int pageNum, PointF at) {
		PDFDocument pdf=h2xPdf(); if(pdf==null||at==null)return null; PDFPage p=null;
		try{p=(PDFPage)pdf.loadPage(pageNum); PDFAnnotation[] aa=p.getAnnotations(); if(aa==null)return null;
			for(int i=aa.length-1;i>=0;i--){PDFAnnotation a=aa[i]; if(a==null||a.getType()!=PDFAnnotation.TYPE_FREE_TEXT)continue; Rect r=a.getRect(); float pad=8f; if(at.x>=r.x0-pad&&at.x<=r.x1+pad&&at.y>=r.y0-pad&&at.y<=r.y1+pad)return h2xInfoFromAnnotation(i,a);}
		}catch(Exception e){Log.w(APP,"FreeText hit-test failed",e);}finally{if(p!=null)p.destroy();} return null;
	}

	public synchronized H2XFreeTextInfo h2xGetFreeText(int pageNum,int annotIndex){
		PDFDocument pdf=h2xPdf(); if(pdf==null)return null; PDFPage p=null;
		try{p=(PDFPage)pdf.loadPage(pageNum);PDFAnnotation[] aa=p.getAnnotations();if(aa==null||annotIndex<0||annotIndex>=aa.length)return null;PDFAnnotation a=aa[annotIndex];if(a==null||a.getType()!=PDFAnnotation.TYPE_FREE_TEXT)return null;return h2xInfoFromAnnotation(annotIndex,a);}
		catch(Exception e){Log.w(APP,"FreeText read failed",e);return null;}finally{if(p!=null)p.destroy();}
	}

	private PDFAnnotation h2xAnnotAt(PDFPage p,int index){PDFAnnotation[] aa=p.getAnnotations();return aa!=null&&index>=0&&index<aa.length?aa[index]:null;}

	public synchronized boolean h2xUpdateFreeText(int pageNum,int annotIndex,String text,String fontName,float fontSize,float[] color,float[] backgroundColor,int alignment,Rect rect){
		PDFDocument pdf=h2xPdf();if(pdf==null)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Edit Free Text");p=(PDFPage)pdf.loadPage(pageNum);PDFAnnotation a=h2xAnnotAt(p,annotIndex);if(a==null||a.getType()!=PDFAnnotation.TYPE_FREE_TEXT){h2xAbandon(pdf);return false;}
			boolean callout=false;try{String old=a.hasSubject()?a.getSubject():null;callout=old!=null&&old.contains("|callout=1");}catch(Exception ignored){}
			Point[] oldLine=null;if(callout)try{oldLine=a.getCalloutLine();}catch(Throwable ignored){}
			if(text!=null)a.setContents(text);if(rect!=null)a.setRect(rect);h2xApplyFreeTextAppearance(a,text==null?a.getContents():text,fontName,fontSize,color,a.getRect());a.setColor(backgroundColor==null?new float[]{}:backgroundColor);a.setQuadding(Math.max(0,Math.min(2,alignment)));a.setSubject(h2xEncodeFreeTextStyle(fontName,fontSize,color,backgroundColor,alignment)+(callout?"|callout=1":""));
			if(callout&&oldLine!=null&&oldLine.length>=2){Rect rr=a.getRect();Point target=oldLine[0];Point edge=new Point(rr.x0,Math.max(rr.y0,Math.min(rr.y1,target.y)));try{a.setCalloutLine(new Point[]{target,edge});a.setCalloutStyle(PDFAnnotation.LINE_ENDING_OPEN_ARROW);}catch(Throwable ignored){}}
			a.update();p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;
		}catch(Exception e){h2xAbandon(pdf);Log.e(APP,"FreeText update failed",e);return false;}finally{if(p!=null)p.destroy();}
	}

	public synchronized boolean h2xUpdateFreeTextCalloutTarget(int pageNum,int annotIndex,Point target){
		PDFDocument pdf=h2xPdf();if(pdf==null||target==null)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Move Callout Arrow");p=(PDFPage)pdf.loadPage(pageNum);PDFAnnotation a=h2xAnnotAt(p,annotIndex);if(a==null||a.getType()!=PDFAnnotation.TYPE_FREE_TEXT){h2xAbandon(pdf);return false;}Rect r=a.getRect();Point edge=new Point(r.x0,Math.max(r.y0,Math.min(r.y1,target.y)));a.setIntent(PDFAnnotation.IT_FREETEXT_CALLOUT);a.setCalloutLine(new Point[]{new Point(target.x,target.y),edge});a.setCalloutStyle(PDFAnnotation.LINE_ENDING_OPEN_ARROW);String sub=a.hasSubject()?a.getSubject():null;if(sub==null||!sub.contains("|callout=1"))a.setSubject((sub==null?"H2XFT":sub)+"|callout=1");a.update();p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}catch(Exception e){h2xAbandon(pdf);Log.e(APP,"Callout target update failed",e);return false;}finally{if(p!=null)p.destroy();}
	}
	public synchronized boolean h2xUpdateFreeText(int pageNum,int annotIndex,String text,String fontName,float fontSize,float[] color,Rect rect){return h2xUpdateFreeText(pageNum,annotIndex,text,fontName,fontSize,color,null,0,rect);}


	public synchronized boolean h2xDeleteFreeText(int pageNum,int annotIndex){
		PDFDocument pdf=h2xPdf();if(pdf==null)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Delete Free Text");p=(PDFPage)pdf.loadPage(pageNum);PDFAnnotation a=h2xAnnotAt(p,annotIndex);if(a==null||a.getType()!=PDFAnnotation.TYPE_FREE_TEXT){h2xAbandon(pdf);return false;}p.deleteAnnotation(a);p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}
		catch(Exception e){h2xAbandon(pdf);Log.e(APP,"FreeText delete failed",e);return false;}finally{if(p!=null)p.destroy();}
	}


	/* H2X Reader v2.0 Core PDF Edit ------------------------------------------------ */
	public static class H2XTextBlockInfo {
		public final Rect rect; public final String text; public final float fontSize; public final int argb;
		H2XTextBlockInfo(Rect r,String t,float size,int color){rect=r;text=t==null?"":t;fontSize=size;argb=color;}
	}
	public static class H2XImageBlockInfo {
		public final Rect rect;
		H2XImageBlockInfo(Rect r){rect=r;}
	}
	private static boolean h2xContains(Rect r, PointF p, float pad){return r!=null&&p!=null&&p.x>=r.x0-pad&&p.x<=r.x1+pad&&p.y>=r.y0-pad&&p.y<=r.y1+pad;}

	public synchronized H2XTextBlockInfo h2xFindTextBlockAt(int pageNum, PointF at){
		Page pg=null; StructuredText st=null;
		try{
			pg=doc.loadPage(pageNum); st=pg.toStructuredText("preserve-whitespace"); StructuredText.TextBlock[] blocks=st.getBlocks();
			if(blocks==null)return null; H2XTextBlockInfo best=null; float bestArea=Float.MAX_VALUE;
			for(StructuredText.TextBlock b:blocks){if(b==null||b.bbox==null||!h2xContains(b.bbox,at,5f))continue;StringBuilder txt=new StringBuilder();float sz=14f;int color=0xFF111111;
				if(b.lines!=null)for(StructuredText.TextLine line:b.lines){if(line==null||line.chars==null)continue;for(StructuredText.TextChar ch:line.chars){if(ch==null)continue;txt.appendCodePoint(ch.c);color=ch.argb;if(ch.quad!=null){Rect qr=ch.quad.toRect();sz=Math.max(6f,qr.y1-qr.y0);}}txt.append('\n');}
				float area=Math.max(1f,(b.bbox.x1-b.bbox.x0)*(b.bbox.y1-b.bbox.y0)); if(area<bestArea){bestArea=area;best=new H2XTextBlockInfo(new Rect(b.bbox),txt.toString().trim(),sz,color);}
			}return best;
		}catch(Throwable e){Log.w(APP,"Text block hit-test failed",e);return null;}finally{if(st!=null)try{st.destroy();}catch(Throwable ignored){} if(pg!=null)try{pg.destroy();}catch(Throwable ignored){}}
	}

	public synchronized H2XImageBlockInfo h2xFindImageBlockAt(int pageNum, final PointF at){
		Page pg=null; StructuredText st=null;
		try{
			pg=doc.loadPage(pageNum); st=pg.toStructuredText("preserve-images"); final Rect[] hit=new Rect[]{null}; final float[] best=new float[]{Float.MAX_VALUE};
			st.walk(new StructuredTextWalker(){
				public void onImageBlock(Rect bbox, Matrix transform, Image image){if(bbox!=null&&h2xContains(bbox,at,5f)){float a=Math.max(1f,(bbox.x1-bbox.x0)*(bbox.y1-bbox.y0));if(a<best[0]){best[0]=a;hit[0]=new Rect(bbox);}}}
				public void beginTextBlock(Rect bbox,int flags){} public void endTextBlock(){} public void beginLine(Rect bbox,int wmode,Point dir){} public void endLine(){}
				public void onChar(int c,Point origin,Font font,float size,Quad q,int argb,int flags,int bidi){} public void beginStruct(String standard,String raw,int index){} public void endStruct(){}
				public void onVector(Rect bbox, StructuredTextWalker.VectorInfo info, int argb){}
			}); return hit[0]==null?null:new H2XImageBlockInfo(hit[0]);
		}catch(Throwable e){Log.w(APP,"Image block hit-test failed",e);return null;}finally{if(st!=null)try{st.destroy();}catch(Throwable ignored){} if(pg!=null)try{pg.destroy();}catch(Throwable ignored){}}
	}

	private PDFAnnotation h2xCreateEditText(PDFPage p,Rect rect,String text,String fontName,float fontSize,float[] color){
		PDFAnnotation a=p.createAnnotation(PDFAnnotation.TYPE_FREE_TEXT);a.setRect(rect);a.setContents(text==null?"":text);h2xApplyFreeTextAppearance(a,text,fontName,fontSize,color,rect);a.setColor(new float[]{});a.setQuadding(0);a.setSubject("H2XEDIT_TEXT");a.setOpacity(1f);a.update();return a;
	}
	public synchronized boolean h2xAddEditText(int pageNum,PointF at,String text,String fontName,float fontSize,float[] color){
		PDFDocument pdf=h2xPdf();if(pdf==null||at==null||text==null||text.trim().isEmpty())return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Add PDF Text");p=(PDFPage)pdf.loadPage(pageNum);float w=Math.max(120f,Math.min(360f,text.length()*fontSize*.58f));Rect r=new Rect(at.x,at.y,at.x+w,at.y+Math.max(40f,fontSize*2.8f));h2xCreateEditText(p,r,text.trim(),fontName,fontSize,color);p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Add edit text failed",e);return false;}finally{if(p!=null)p.destroy();}
	}
	public synchronized boolean h2xReplaceTextBlock(int pageNum,H2XTextBlockInfo info,String text,String fontName,float fontSize,float[] color){
		PDFDocument pdf=h2xPdf();if(pdf==null||info==null||info.rect==null||text==null)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Edit Existing PDF Text");p=(PDFPage)pdf.loadPage(pageNum);PDFAnnotation red=p.createAnnotation(PDFAnnotation.TYPE_REDACT);red.setRect(info.rect);red.setInteriorColor(new float[]{1f,1f,1f});red.update();red.applyRedaction(false,PDFPage.REDACT_IMAGE_NONE,PDFPage.REDACT_LINE_ART_NONE,PDFPage.REDACT_TEXT_REMOVE);h2xCreateEditText(p,new Rect(info.rect),text,fontName,fontSize,color);p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Replace PDF text failed",e);return false;}finally{if(p!=null)p.destroy();}
	}
	public synchronized boolean h2xDeleteImageBlock(int pageNum,H2XImageBlockInfo info){
		PDFDocument pdf=h2xPdf();if(pdf==null||info==null||info.rect==null)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Delete PDF Image");p=(PDFPage)pdf.loadPage(pageNum);PDFAnnotation red=p.createAnnotation(PDFAnnotation.TYPE_REDACT);red.setRect(info.rect);red.setInteriorColor(new float[]{1f,1f,1f});red.update();red.applyRedaction(false,PDFPage.REDACT_IMAGE_REMOVE,PDFPage.REDACT_LINE_ART_NONE,PDFPage.REDACT_TEXT_NONE);p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Delete image failed",e);return false;}finally{if(p!=null)p.destroy();}
	}
	public synchronized boolean h2xAddImageStamp(int pageNum,PointF at,byte[] bytes){
		PDFDocument pdf=h2xPdf();if(pdf==null||at==null||bytes==null||bytes.length==0)return false;PDFPage p=null;Image img=null;try{h2xBegin(pdf,"H2X Add PDF Image");p=(PDFPage)pdf.loadPage(pageNum);img=new Image(bytes);float iw=Math.max(1,img.getWidth()),ih=Math.max(1,img.getHeight());float w=Math.min(260f,Math.max(100f,iw*.35f));float h=w*ih/iw;PDFAnnotation a=p.createAnnotation(PDFAnnotation.TYPE_STAMP);a.setIntent(PDFAnnotation.IT_STAMP_IMAGE);a.setRect(new Rect(at.x,at.y,at.x+w,at.y+h));a.setStampImage(img);a.setSubject("H2XEDIT_IMAGE");a.update();p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Add image stamp failed",e);return false;}finally{if(img!=null)try{img.destroy();}catch(Throwable ignored){}if(p!=null)p.destroy();}
	}
	public static class H2XImageStampInfo { public final int index; public final Rect rect; H2XImageStampInfo(int i,Rect r){index=i;rect=r;} }
	public synchronized H2XImageStampInfo h2xFindImageStampAt(int pageNum,PointF at){PDFDocument pdf=h2xPdf();if(pdf==null||at==null)return null;PDFPage p=null;try{p=(PDFPage)pdf.loadPage(pageNum);PDFAnnotation[] aa=p.getAnnotations();if(aa==null)return null;for(int i=aa.length-1;i>=0;i--){PDFAnnotation a=aa[i];if(a==null||a.getType()!=PDFAnnotation.TYPE_STAMP)continue;String sub=null;try{sub=a.hasSubject()?a.getSubject():null;}catch(Throwable ignored){}if(sub==null||!sub.contains("H2XEDIT_IMAGE"))continue;Rect r=a.getRect();if(h2xContains(r,at,8f))return new H2XImageStampInfo(i,new Rect(r));}return null;}catch(Throwable e){Log.w(APP,"Image stamp hit-test failed",e);return null;}finally{if(p!=null)p.destroy();}}
	public synchronized boolean h2xUpdateImageStampRect(int pageNum,int index,Rect rect){PDFDocument pdf=h2xPdf();if(pdf==null||rect==null)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Move/Resize Image");p=(PDFPage)pdf.loadPage(pageNum);PDFAnnotation a=h2xAnnotAt(p,index);if(a==null||a.getType()!=PDFAnnotation.TYPE_STAMP){h2xAbandon(pdf);return false;}a.setRect(rect);a.update();p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Image rect update failed",e);return false;}finally{if(p!=null)p.destroy();}}
	public synchronized boolean h2xDeleteImageStamp(int pageNum,int index){PDFDocument pdf=h2xPdf();if(pdf==null)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Delete Image");p=(PDFPage)pdf.loadPage(pageNum);PDFAnnotation a=h2xAnnotAt(p,index);if(a==null||a.getType()!=PDFAnnotation.TYPE_STAMP){h2xAbandon(pdf);return false;}p.deleteAnnotation(a);p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Image stamp delete failed",e);return false;}finally{if(p!=null)p.destroy();}}
	public synchronized boolean h2xReplaceImageBlock(int pageNum,H2XImageBlockInfo info,byte[] bytes){
		if(info==null||info.rect==null)return false;PDFDocument pdf=h2xPdf();if(pdf==null||bytes==null||bytes.length==0)return false;PDFPage p=null;Image img=null;try{h2xBegin(pdf,"H2X Replace PDF Image");p=(PDFPage)pdf.loadPage(pageNum);PDFAnnotation red=p.createAnnotation(PDFAnnotation.TYPE_REDACT);red.setRect(info.rect);red.setInteriorColor(new float[]{1f,1f,1f});red.update();red.applyRedaction(false,PDFPage.REDACT_IMAGE_REMOVE,PDFPage.REDACT_LINE_ART_NONE,PDFPage.REDACT_TEXT_NONE);img=new Image(bytes);PDFAnnotation a=p.createAnnotation(PDFAnnotation.TYPE_STAMP);a.setIntent(PDFAnnotation.IT_STAMP_IMAGE);a.setRect(new Rect(info.rect));a.setStampImage(img);a.setSubject("H2XEDIT_IMAGE");a.update();p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Replace image failed",e);return false;}finally{if(img!=null)try{img.destroy();}catch(Throwable ignored){}if(p!=null)p.destroy();}
	}


	public synchronized boolean h2xDeleteTextBlock(int pageNum,H2XTextBlockInfo info){
		PDFDocument pdf=h2xPdf();if(pdf==null||info==null||info.rect==null)return false;PDFPage p=null;
		try{h2xBegin(pdf,"H2X Delete PDF Text");p=(PDFPage)pdf.loadPage(pageNum);PDFAnnotation red=p.createAnnotation(PDFAnnotation.TYPE_REDACT);red.setRect(info.rect);red.setInteriorColor(new float[]{1f,1f,1f});red.update();red.applyRedaction(false,PDFPage.REDACT_IMAGE_NONE,PDFPage.REDACT_LINE_ART_NONE,PDFPage.REDACT_TEXT_REMOVE);p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}
		catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Delete text failed",e);return false;}finally{if(p!=null)p.destroy();}
	}


	/* H2X Reader v2.3 Text Recognition / OCR-ready --------------------------- */
	public static class H2XTextRecognitionInfo {
		public final int page; public final String text; public final int chars; public final boolean hasNativeText;
		H2XTextRecognitionInfo(int p,String t){page=p;text=t==null?"":t;chars=text.trim().length();hasNativeText=chars>0;}
	}
	public synchronized H2XTextRecognitionInfo h2xExtractPageText(int pageNum){
		Page pg=null; StructuredText st=null;
		try{
			pg=doc.loadPage(pageNum); st=pg.toStructuredText("preserve-whitespace,dehyphenate");
			StringBuilder out=new StringBuilder(); StructuredText.TextBlock[] blocks=st.getBlocks();
			if(blocks!=null)for(StructuredText.TextBlock b:blocks){if(b==null||b.lines==null)continue;for(StructuredText.TextLine line:b.lines){if(line==null||line.chars==null)continue;for(StructuredText.TextChar ch:line.chars){if(ch!=null)out.appendCodePoint(ch.c);}out.append('\n');}if(out.length()>0)out.append('\n');}
			return new H2XTextRecognitionInfo(pageNum,out.toString().trim());
		}catch(Throwable e){Log.w(APP,"Text recognition failed page "+pageNum,e);return new H2XTextRecognitionInfo(pageNum,"");}
		finally{if(st!=null)try{st.destroy();}catch(Throwable ignored){}if(pg!=null)try{pg.destroy();}catch(Throwable ignored){}}
	}
	public synchronized boolean h2xPageHasNativeText(int pageNum){return h2xExtractPageText(pageNum).hasNativeText;}
	public int h2xPageCount(){return countPages();}

	/** Render a page at OCR-friendly resolution without changing the visible ReaderView. */
	public synchronized Bitmap h2xRenderPageForOcr(int pageNum,int maxDimension){
		if(pageNum<0||pageNum>=pageCount)return null;
		try{
			PointF size=getPageSize(pageNum); if(size==null||size.x<=0||size.y<=0)return null;
			int max=Math.max(1200,Math.min(2600,maxDimension));
			float scale=max/Math.max(size.x,size.y);
			int w=Math.max(1,Math.round(size.x*scale)),h=Math.max(1,Math.round(size.y*scale));
			Bitmap bm=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888); bm.eraseColor(0xFFFFFFFF);
			drawPage(bm,pageNum,w,h,0,0,w,h,new Cookie());
			return bm;
		}catch(Throwable e){Log.e(APP,"OCR page render failed: "+pageNum,e);return null;}
	}

	public static class H2XLinkInfo { public final int index; public final Rect rect; public final String uri; H2XLinkInfo(int i,Rect r,String u){index=i;rect=r;uri=u;} }
	public synchronized H2XLinkInfo h2xFindLinkAt(int pageNum,PointF at){PDFDocument pdf=h2xPdf();if(pdf==null||at==null)return null;PDFPage p=null;try{p=(PDFPage)pdf.loadPage(pageNum);Link[] links=p.getLinks();if(links==null)return null;for(int i=links.length-1;i>=0;i--){Link l=links[i];if(l==null)continue;Rect r=l.getBounds();if(h2xContains(r,at,6f)){String u=l.getURI();for(Link x:links)if(x!=null)try{x.destroy();}catch(Throwable ignored){}return new H2XLinkInfo(i,new Rect(r),u);}}for(Link x:links)if(x!=null)try{x.destroy();}catch(Throwable ignored){}return null;}catch(Throwable e){Log.w(APP,"Link hit-test failed",e);return null;}finally{if(p!=null)p.destroy();}}
	public synchronized boolean h2xAddUriLink(int pageNum,Rect rect,String uri){PDFDocument pdf=h2xPdf();if(pdf==null||rect==null||uri==null||uri.trim().isEmpty())return false;PDFPage p=null;Link l=null;try{h2xBegin(pdf,"H2X Add Link");p=(PDFPage)pdf.loadPage(pageNum);l=p.createLink(rect,uri.trim());p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Add link failed",e);return false;}finally{if(l!=null)try{l.destroy();}catch(Throwable ignored){}if(p!=null)p.destroy();}}
	public synchronized boolean h2xAddPageLink(int pageNum,Rect rect,int targetPage){PDFDocument pdf=h2xPdf();if(pdf==null||rect==null||targetPage<0||targetPage>=pageCount)return false;PDFPage p=null;Link l=null;try{h2xBegin(pdf,"H2X Add Page Link");p=(PDFPage)pdf.loadPage(pageNum);l=p.createLinkFit(rect,targetPage);p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Add page link failed",e);return false;}finally{if(l!=null)try{l.destroy();}catch(Throwable ignored){}if(p!=null)p.destroy();}}
	public synchronized boolean h2xUpdateLink(int pageNum,int index,String uri){PDFDocument pdf=h2xPdf();if(pdf==null||uri==null)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Edit Link");p=(PDFPage)pdf.loadPage(pageNum);Link[] links=p.getLinks();if(links==null||index<0||index>=links.length){h2xAbandon(pdf);return false;}links[index].setURI(uri.trim());for(Link x:links)if(x!=null)try{x.destroy();}catch(Throwable ignored){}p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Edit link failed",e);return false;}finally{if(p!=null)p.destroy();}}
	public synchronized boolean h2xDeleteLink(int pageNum,int index){PDFDocument pdf=h2xPdf();if(pdf==null)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Delete Link");p=(PDFPage)pdf.loadPage(pageNum);Link[] links=p.getLinks();if(links==null||index<0||index>=links.length){h2xAbandon(pdf);return false;}p.deleteLink(links[index]);for(Link x:links)if(x!=null)try{x.destroy();}catch(Throwable ignored){}p.update();h2xEnd(pdf);h2xInvalidatePageCache(pageNum);return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Delete link failed",e);return false;}finally{if(p!=null)p.destroy();}}

	public synchronized boolean h2xRotatePage(int pageNum,int delta){PDFDocument pdf=h2xPdf();if(pdf==null||pageNum<0||pageNum>=pageCount)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Rotate Page");p=(PDFPage)pdf.loadPage(pageNum);com.artifex.mupdf.fitz.PDFObject obj=p.getObject();int old=0;try{com.artifex.mupdf.fitz.PDFObject r=obj.getInheritable("Rotate");if(r!=null)old=r.asInteger();}catch(Throwable ignored){}int next=((old+delta)%360+360)%360;obj.put("Rotate",next);p.update();h2xEnd(pdf);h2xInvalidateAllPageCache();return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Rotate page failed",e);return false;}finally{if(p!=null)p.destroy();}}
	public synchronized boolean h2xCropPage(int pageNum,float left,float top,float right,float bottom){PDFDocument pdf=h2xPdf();if(pdf==null||pageNum<0||pageNum>=pageCount)return false;PDFPage p=null;try{left=Math.max(0,Math.min(.45f,left));top=Math.max(0,Math.min(.45f,top));right=Math.max(0,Math.min(.45f,right));bottom=Math.max(0,Math.min(.45f,bottom));h2xBegin(pdf,"H2X Crop Page");p=(PDFPage)pdf.loadPage(pageNum);Rect b=p.getBounds(Page.MEDIA_BOX);float w=b.x1-b.x0,h=b.y1-b.y0;Rect c=new Rect(b.x0+w*left,b.y0+h*top,b.x1-w*right,b.y1-h*bottom);if(c.x1-c.x0<36||c.y1-c.y0<36){h2xAbandon(pdf);return false;}p.setCropBox(c);p.update();h2xEnd(pdf);h2xInvalidateAllPageCache();return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Crop page failed",e);return false;}finally{if(p!=null)p.destroy();}}
	public synchronized boolean h2xResetCropPage(int pageNum){PDFDocument pdf=h2xPdf();if(pdf==null)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Reset Crop");p=(PDFPage)pdf.loadPage(pageNum);p.setCropBox(p.getBounds(Page.MEDIA_BOX));p.update();h2xEnd(pdf);h2xInvalidateAllPageCache();return true;}catch(Throwable e){h2xAbandon(pdf);return false;}finally{if(p!=null)p.destroy();}}

	public synchronized boolean h2xDeletePage(int pageNum){PDFDocument pdf=h2xPdf();if(pdf==null||pageCount<=1||pageNum<0||pageNum>=pageCount)return false;try{h2xBegin(pdf,"H2X Delete Page");pdf.deletePage(pageNum);h2xEnd(pdf);h2xRefreshPageCount();h2xInvalidateAllPageCache();return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Delete page failed",e);return false;}}
	public synchronized boolean h2xDuplicatePage(int pageNum){PDFDocument pdf=h2xPdf();if(pdf==null||pageNum<0||pageNum>=pageCount)return false;try{h2xBegin(pdf,"H2X Duplicate Page");int[] order=new int[pageCount+1];int k=0;for(int i=0;i<pageCount;i++){order[k++]=i;if(i==pageNum)order[k++]=i;}pdf.rearrangePages(order);h2xEnd(pdf);h2xRefreshPageCount();h2xInvalidateAllPageCache();return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Duplicate page failed",e);return false;}}
	public synchronized boolean h2xMovePage(int from,int to){PDFDocument pdf=h2xPdf();if(pdf==null||from<0||from>=pageCount||to<0||to>=pageCount)return false;if(from==to)return true;try{h2xBegin(pdf,"H2X Move Page");ArrayList<Integer> list=new ArrayList<Integer>();for(int i=0;i<pageCount;i++)if(i!=from)list.add(i);list.add(Math.max(0,Math.min(to,list.size())),from);int[] order=new int[pageCount];for(int i=0;i<pageCount;i++)order[i]=list.get(i);pdf.rearrangePages(order);h2xEnd(pdf);h2xInvalidateAllPageCache();return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Move page failed",e);return false;}}
	public synchronized boolean h2xInsertBlankPage(int afterPage){PDFDocument pdf=h2xPdf();if(pdf==null)return false;PDFPage ref=null;try{h2xBegin(pdf,"H2X Insert Blank Page");Rect media=new Rect(0,0,595,842);if(pageCount>0){ref=(PDFPage)pdf.loadPage(Math.max(0,Math.min(pageCount-1,afterPage)));media=ref.getBounds(Page.MEDIA_BOX);}com.artifex.mupdf.fitz.PDFObject obj=pdf.addPage(media,0,null,"");pdf.insertPage(Math.max(0,Math.min(pageCount,afterPage+1)),obj);h2xEnd(pdf);h2xRefreshPageCount();h2xInvalidateAllPageCache();return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Insert blank page failed",e);return false;}finally{if(ref!=null)try{ref.destroy();}catch(Throwable ignored){}}}
	public synchronized boolean h2xMergePdfBytes(byte[] bytes){PDFDocument pdf=h2xPdf();if(pdf==null||bytes==null||bytes.length==0)return false;Document srcDoc=null;try{srcDoc=Document.openDocument(bytes,"application/pdf");if(srcDoc==null||!srcDoc.isPDF())return false;PDFDocument src=srcDoc.asPDF();h2xBegin(pdf,"H2X Merge PDF");int n=src.countPages();for(int i=0;i<n;i++)pdf.graftPage(-1,src,i);h2xEnd(pdf);h2xRefreshPageCount();h2xInvalidateAllPageCache();return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Merge PDF failed",e);return false;}finally{if(srcDoc!=null)try{srcDoc.destroy();}catch(Throwable ignored){}}}
	public synchronized boolean h2xSavePageRangeToFile(String filename,int from,int to){PDFDocument src=h2xPdf();if(src==null||filename==null)return false;from=Math.max(0,from);to=Math.min(pageCount-1,to);if(from>to)return false;PDFDocument dst=null;try{dst=new PDFDocument();for(int i=from;i<=to;i++)dst.graftPage(-1,src,i);dst.save(filename,"garbage=deduplicate,compress,appearance=yes");return true;}catch(Throwable e){Log.e(APP,"Export pages failed",e);return false;}finally{if(dst!=null)try{dst.destroy();}catch(Throwable ignored){}}}

	private PDFAnnotation h2xCreateOverlay(PDFPage p,Rect r,String text,float fontSize,float opacity,float[] color,int align,String subject){PDFAnnotation a=p.createAnnotation(PDFAnnotation.TYPE_FREE_TEXT);a.setRect(r);a.setContents(text==null?"":text);h2xApplyFreeTextAppearance(a,text,"Helvetica",fontSize,color,r);try{a.setColor(new float[]{});}catch(Throwable ignored){}try{a.setQuadding(align);}catch(Throwable ignored){}try{a.setOpacity(Math.max(.05f,Math.min(1f,opacity)));}catch(Throwable ignored){}try{a.setSubject(subject);}catch(Throwable ignored){}a.update();return a;}
	public synchronized boolean h2xAddOverlayRange(String kind,String template,int from,int to,int position,float fontSize,float opacity,float[] color){PDFDocument pdf=h2xPdf();if(pdf==null||template==null)return false;from=Math.max(0,from);to=Math.min(pageCount-1,to);if(from>to)return false;try{h2xBegin(pdf,"H2X "+kind);for(int i=from;i<=to;i++){PDFPage p=(PDFPage)pdf.loadPage(i);try{Rect b=p.getBounds();float w=b.x1-b.x0,h=b.y1-b.y0;float boxW=Math.min(w*.8f,Math.max(100f,template.length()*fontSize*.62f));float boxH=Math.max(28f,fontSize*2.2f);float x=b.x0+18,y=b.y0+14;int align=0;if(position==1||position==4||position==6){x=b.x0+(w-boxW)/2;align=1;}else if(position==2||position==5){x=b.x1-boxW-18;align=2;}if(position>=3&&position<=5)y=b.y1-boxH-14;else if(position==6)y=b.y0+(h-boxH)/2;String txt=template.replace("{n}",String.valueOf(i+1)).replace("{total}",String.valueOf(pageCount));h2xCreateOverlay(p,new Rect(x,y,x+boxW,y+boxH),txt,fontSize,opacity,color,align,"H2X_OVERLAY:"+kind);p.update();}finally{p.destroy();}}h2xEnd(pdf);h2xInvalidateAllPageCache();return true;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Add overlay failed",e);return false;}}
	public synchronized int h2xDeleteOverlays(String kind){PDFDocument pdf=h2xPdf();if(pdf==null)return 0;int removed=0;try{h2xBegin(pdf,"H2X Remove Overlays");for(int i=0;i<pageCount;i++){PDFPage p=(PDFPage)pdf.loadPage(i);try{PDFAnnotation[] aa=p.getAnnotations();if(aa==null)continue;for(PDFAnnotation a:aa){if(a==null)continue;String sub=null;try{sub=a.hasSubject()?a.getSubject():null;}catch(Throwable ignored){}if(sub!=null&&sub.startsWith("H2X_OVERLAY:")&&(kind==null||sub.equals("H2X_OVERLAY:"+kind))){p.deleteAnnotation(a);removed++;}}p.update();}finally{p.destroy();}}h2xEnd(pdf);h2xInvalidateAllPageCache();return removed;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Remove overlays failed",e);return removed;}}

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
	// H2X v2.2 - Interactive PDF forms
	public static class H2XFormField {
		public int page,index,type; public String name,label,value; public String[] options;
		public boolean readOnly,multiline,password,signed; public int signatureStatus; public Rect bounds;
		H2XFormField(int pg,int ix,PDFWidget w){page=pg;index=ix;type=w.getFieldType();
			try{name=w.getName();}catch(Throwable e){name=null;} try{label=w.getLabel();}catch(Throwable e){label=null;}
			try{value=w.getValue();}catch(Throwable e){value="";} try{options=w.getOptions();}catch(Throwable e){options=null;}
			try{readOnly=w.isReadOnly();}catch(Throwable e){readOnly=false;} try{multiline=w.isMultiline();}catch(Throwable e){multiline=false;}
			try{password=w.isPassword();}catch(Throwable e){password=false;} try{bounds=new Rect(w.getBounds());}catch(Throwable e){bounds=null;}
			if(type==PDFWidget.TYPE_SIGNATURE){try{signed=w.isSigned();}catch(Throwable e){signed=false;}try{signatureStatus=w.validateSignature();}catch(Throwable e){signatureStatus=-1;}}
		}
		public String displayName(){String s=label;if(s==null||s.trim().isEmpty())s=name;if(s==null||s.trim().isEmpty())s="Field "+(index+1);return s;}
	}
	public synchronized ArrayList<H2XFormField> h2xListFormFields(int maxFields){
		ArrayList<H2XFormField> out=new ArrayList<>();PDFDocument pdf=h2xPdf();if(pdf==null)return out;int cap=Math.max(1,maxFields);
		for(int pg=0;pg<pageCount&&out.size()<cap;pg++){PDFPage p=null;try{p=(PDFPage)pdf.loadPage(pg);PDFWidget[] ww=p.getWidgets();if(ww==null)continue;for(int i=0;i<ww.length&&out.size()<cap;i++)if(ww[i]!=null)out.add(new H2XFormField(pg,i,ww[i]));}catch(Throwable e){Log.w(APP,"Form scan page "+pg,e);}finally{if(p!=null)p.destroy();}}return out;
	}
	private PDFWidget h2xWidgetAt(PDFPage p,int index){PDFWidget[] ww=p.getWidgets();return ww!=null&&index>=0&&index<ww.length?ww[index]:null;}
	public synchronized boolean h2xSetFormText(int pageNum,int index,String value){PDFDocument pdf=h2xPdf();if(pdf==null)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Fill Text Field");p=(PDFPage)pdf.loadPage(pageNum);PDFWidget w=h2xWidgetAt(p,index);if(w==null||w.isReadOnly()||w.getFieldType()!=PDFWidget.TYPE_TEXT){h2xAbandon(pdf);return false;}boolean ok=w.setTextValue(value==null?"":value);p.update();if(ok)h2xEnd(pdf);else h2xAbandon(pdf);h2xInvalidatePageCache(pageNum);return ok;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Set form text failed",e);return false;}finally{if(p!=null)p.destroy();}}
	public synchronized boolean h2xSetFormChoice(int pageNum,int index,String value){PDFDocument pdf=h2xPdf();if(pdf==null)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Fill Choice Field");p=(PDFPage)pdf.loadPage(pageNum);PDFWidget w=h2xWidgetAt(p,index);if(w==null||w.isReadOnly()||!(w.getFieldType()==PDFWidget.TYPE_COMBOBOX||w.getFieldType()==PDFWidget.TYPE_LISTBOX)){h2xAbandon(pdf);return false;}boolean ok=w.setChoiceValue(value);p.update();if(ok)h2xEnd(pdf);else h2xAbandon(pdf);h2xInvalidatePageCache(pageNum);return ok;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Set form choice failed",e);return false;}finally{if(p!=null)p.destroy();}}
	public synchronized boolean h2xToggleFormButton(int pageNum,int index){PDFDocument pdf=h2xPdf();if(pdf==null)return false;PDFPage p=null;try{h2xBegin(pdf,"H2X Toggle Form Field");p=(PDFPage)pdf.loadPage(pageNum);PDFWidget w=h2xWidgetAt(p,index);if(w==null||w.isReadOnly()||!(w.getFieldType()==PDFWidget.TYPE_CHECKBOX||w.getFieldType()==PDFWidget.TYPE_RADIOBUTTON)){h2xAbandon(pdf);return false;}boolean ok=w.toggle();p.update();if(ok)h2xEnd(pdf);else h2xAbandon(pdf);h2xInvalidatePageCache(pageNum);return ok;}catch(Throwable e){h2xAbandon(pdf);Log.e(APP,"Toggle form field failed",e);return false;}finally{if(p!=null)p.destroy();}}

}
