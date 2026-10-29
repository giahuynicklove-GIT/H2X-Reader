package com.artifex.mupdf.viewer;

import com.artifex.mupdf.fitz.Link;

import java.util.LinkedList;
import java.util.ArrayList;
import java.util.NoSuchElementException;
import java.util.Stack;

import android.content.Context;
import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.net.Uri;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.SparseArray;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowManager;
import android.widget.Adapter;
import android.widget.AdapterView;
import android.widget.Scroller;

public class ReaderView
		extends AdapterView<Adapter>
		implements GestureDetector.OnGestureListener, GestureDetector.OnDoubleTapListener, ScaleGestureDetector.OnScaleGestureListener, Runnable {
	private final String APP = "MuPDF";

	public enum H2XAnnotationMode { NONE, INK, HIGHLIGHT, UNDERLINE, STRIKEOUT, NOTE, CALLOUT }
	public enum H2XEditMode { NONE, TEXT, IMAGE, LINK, ADD_TEXT, ADD_IMAGE }
	public interface H2XEditListener { void onEditTap(int page, H2XEditMode mode, PointF point); default void onEditRectChanged(int page,int annotIndex,com.artifex.mupdf.fitz.Rect rect){} }
	public interface H2XAnnotationListener {
		void onInk(int page, PointF[] points);
		void onMarkup(int page, H2XAnnotationMode mode, PointF start, PointF end);
		void onNote(int page, PointF point);
		void onNoteDoubleTap(int page, PointF point);
		void onCallout(int page, PointF target, PointF boxPoint);
		void onNoteTap(int page, PointF point);
		void onNoteLongPress(int page, PointF point);
		void onNoteRectChanged(int page, int annotIndex, com.artifex.mupdf.fitz.Rect rect);
		void onNoteCalloutChanged(int page, int annotIndex, PointF target);
	}
	private H2XAnnotationMode mH2XAnnotationMode = H2XAnnotationMode.NONE;
	private H2XAnnotationListener mH2XAnnotationListener;
	private H2XEditMode mH2XEditMode = H2XEditMode.NONE;
	private H2XEditListener mH2XEditListener;
	private int mH2XSelectedEditPage=-1,mH2XSelectedEditIndex=-1;
	private android.graphics.RectF mH2XSelectedEditRect=null;
	private boolean mH2XMovingEdit=false,mH2XResizingEdit=false;
	private PointF mH2XEditMoveLast=null;
	private final ArrayList<PointF> mH2XStroke = new ArrayList<PointF>();
	private PointF mH2XDragStart;
	private final Paint mH2XLiveInkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Path mH2XLiveInkPath = new Path();
	private int mH2XLiveInkColor = 0xFFFF6A00;
	private float mH2XLiveInkWidth = 5.0f;
	private boolean mH2XLiveInkActive = false;
	private final Paint mH2XLiveMarkupPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private PointF mH2XLiveMarkupStart = null, mH2XLiveMarkupEnd = null;
	private int mH2XLiveMarkupColor = 0x73FFD11F;
	private boolean mH2XAnnotationMultiTouch = false;
	private boolean mH2XRestoreViewportAfterRefresh = false;
	private int mH2XRestoreLeft = 0;
	private int mH2XRestoreTop = 0;
	private int mH2XSelectedNotePage = -1, mH2XSelectedNoteIndex = -1;
	private android.graphics.RectF mH2XSelectedNoteRect = null;
	private final Paint mH2XSelectionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint mH2XHandlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private boolean mH2XResizingNote = false;
	private boolean mH2XMovingNote = false;
	private PointF mH2XMoveLastPagePoint = null;
	private PointF mH2XSelectedCalloutTarget = null;
	private boolean mH2XAdjustingCallout = false;

	public void h2xSetLiveInkColor(int color) {
		mH2XLiveInkColor = color;
		mH2XLiveInkPaint.setColor(color);
		invalidate();
	}

	public void h2xSetLiveInkWidth(float widthPx) {
		mH2XLiveInkWidth = Math.max(1.0f, widthPx);
		mH2XLiveInkPaint.setStrokeWidth(mH2XLiveInkWidth);
		invalidate();
	}

	public void h2xSetLiveMarkupStyle(int color, float opacity) {
		int a = Math.max(26, Math.min(230, Math.round(opacity * 255f)));
		mH2XLiveMarkupColor = (color & 0x00FFFFFF) | (a << 24);
		mH2XLiveMarkupPaint.setStyle(Paint.Style.FILL);
		mH2XLiveMarkupPaint.setColor(mH2XLiveMarkupColor);
		invalidate();
	}

	public void h2xSetAnnotationListener(H2XAnnotationListener l){ mH2XAnnotationListener=l; }
	public void h2xSetAnnotationMode(H2XAnnotationMode m){
		mH2XAnnotationMode=m==null?H2XAnnotationMode.NONE:m;
		if(mH2XAnnotationMode!=H2XAnnotationMode.NONE)mH2XEditMode=H2XEditMode.NONE;
		mH2XStroke.clear();
		mH2XDragStart=null;
		mH2XLiveInkPath.reset();
		mH2XLiveInkActive=false;
		mH2XLiveMarkupStart=null; mH2XLiveMarkupEnd=null;
		invalidate();
	}
	public H2XAnnotationMode h2xGetAnnotationMode(){ return mH2XAnnotationMode; }
	public void h2xSetEditListener(H2XEditListener l){mH2XEditListener=l;}
	public void h2xSetEditMode(H2XEditMode m){mH2XEditMode=m==null?H2XEditMode.NONE:m; if(mH2XEditMode!=H2XEditMode.NONE)h2xSetAnnotationMode(H2XAnnotationMode.NONE); invalidate();}
	public H2XEditMode h2xGetEditMode(){return mH2XEditMode;}
	public void h2xSetSelectedEditObject(int page,int index,com.artifex.mupdf.fitz.Rect rect){mH2XSelectedEditPage=page;mH2XSelectedEditIndex=index;mH2XSelectedEditRect=rect==null?null:new android.graphics.RectF(rect.x0,rect.y0,rect.x1,rect.y1);mH2XMovingEdit=false;mH2XResizingEdit=false;mH2XEditMoveLast=null;invalidate();}
	public void h2xClearSelectedEditObject(){h2xSetSelectedEditObject(-1,-1,null);}
	private android.graphics.RectF h2xSelectedEditReaderRect(){if(mH2XSelectedEditRect==null||mH2XSelectedEditPage!=mCurrent)return null;View v=mChildViews.get(mCurrent);if(!(v instanceof PageView))return null;PageView pv=(PageView)v;PointF a=pv.h2xPagePointToReader(mH2XSelectedEditRect.left,mH2XSelectedEditRect.top);PointF b=pv.h2xPagePointToReader(mH2XSelectedEditRect.right,mH2XSelectedEditRect.bottom);return new android.graphics.RectF(a.x,a.y,b.x,b.y);}
	private boolean h2xOnEditResizeHandle(float x,float y){android.graphics.RectF r=h2xSelectedEditReaderRect();if(r==null)return false;float hit=32f*getResources().getDisplayMetrics().density;return Math.abs(x-r.right)<=hit&&Math.abs(y-r.bottom)<=hit;}

	public void h2xSetSelectedNote(int page, int annotIndex, com.artifex.mupdf.fitz.Rect rect) {
		h2xSetSelectedNote(page,annotIndex,rect,null);
	}
	public void h2xSetSelectedNote(int page, int annotIndex, com.artifex.mupdf.fitz.Rect rect, PointF calloutTarget) {
		mH2XSelectedNotePage = page;
		mH2XSelectedNoteIndex = annotIndex;
		mH2XSelectedNoteRect = rect == null ? null : new android.graphics.RectF(rect.x0, rect.y0, rect.x1, rect.y1);
		mH2XSelectedCalloutTarget = calloutTarget == null ? null : new PointF(calloutTarget.x,calloutTarget.y);
		mH2XResizingNote = false; mH2XMovingNote = false; mH2XAdjustingCallout=false; mH2XMoveLastPagePoint = null;
		invalidate();
	}

	public void h2xClearSelectedNote() { h2xSetSelectedNote(-1,-1,null); }

	private android.graphics.RectF h2xSelectedNoteReaderRect() {
		if (mH2XSelectedNoteRect == null || mH2XSelectedNotePage != mCurrent) return null;
		View v = mChildViews.get(mCurrent);
		if (!(v instanceof PageView)) return null;
		PageView pv = (PageView)v;
		PointF a = pv.h2xPagePointToReader(mH2XSelectedNoteRect.left, mH2XSelectedNoteRect.top);
		PointF b = pv.h2xPagePointToReader(mH2XSelectedNoteRect.right, mH2XSelectedNoteRect.bottom);
		return new android.graphics.RectF(a.x,a.y,b.x,b.y);
	}

	/** Visible selected-note bounds in ReaderView coordinates. Used only for positioning
	 * the compact H2X note property popup; callers get a defensive copy. */
	public android.graphics.RectF h2xGetSelectedNoteReaderRect() {
		android.graphics.RectF r = h2xSelectedNoteReaderRect();
		return r == null ? null : new android.graphics.RectF(r);
	}

	private boolean h2xOnResizeHandle(float x, float y) {
		android.graphics.RectF r=h2xSelectedNoteReaderRect(); if(r==null)return false;
		float hit=32f*getResources().getDisplayMetrics().density;
		return Math.abs(x-r.right)<=hit && Math.abs(y-r.bottom)<=hit;
	}

	private PointF h2xSelectedCalloutReaderPoint(){
		if(mH2XSelectedCalloutTarget==null||mH2XSelectedNotePage!=mCurrent)return null;
		View v=mChildViews.get(mCurrent); if(!(v instanceof PageView))return null;
		return ((PageView)v).h2xPagePointToReader(mH2XSelectedCalloutTarget.x,mH2XSelectedCalloutTarget.y);
	}
	private boolean h2xOnCalloutHandle(float x,float y){
		PointF p=h2xSelectedCalloutReaderPoint(); if(p==null)return false;
		float hit=32f*getResources().getDisplayMetrics().density;
		return Math.abs(x-p.x)<=hit&&Math.abs(y-p.y)<=hit;
	}

	private PointF h2xTouchToPage(float x,float y){
		View v=mChildViews.get(mCurrent);
		return v instanceof PageView ? ((PageView)v).h2xReaderPointToPage(x,y) : null;
	}
	private boolean h2xHandleAnnotationTouch(MotionEvent event){
		if(mH2XAnnotationMode==H2XAnnotationMode.NONE) return false;

		// One finger = annotation. Two fingers = navigation only.
		// Once a multi-touch gesture has started, suppress any NOTE placement
		// until the whole gesture ends.
		if(event.getPointerCount() >= 2){
			mH2XAnnotationMultiTouch = true;
			mH2XStroke.clear();
			mH2XDragStart=null;
			mH2XLiveInkPath.reset();
			mH2XLiveInkActive=false;
			mH2XLiveMarkupStart=null; mH2XLiveMarkupEnd=null; invalidate();
			return false;
		}
		if(mH2XAnnotationMultiTouch){
			int action = event.getActionMasked();
			if(action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
				mH2XAnnotationMultiTouch = false;
			return false;
		}

		PointF p=h2xTouchToPage(event.getX(),event.getY()); if(p==null) return true;
		int a=event.getActionMasked();
		if(mH2XAnnotationMode==H2XAnnotationMode.NOTE || mH2XAnnotationMode==H2XAnnotationMode.CALLOUT){
			return false; // single tap / long press / double tap handled by GestureDetector
		}
		if(mH2XAnnotationMode==H2XAnnotationMode.INK){
			float rx=event.getX(), ry=event.getY();
			if(a==MotionEvent.ACTION_DOWN){
				mH2XStroke.clear();mH2XStroke.add(p);
				mH2XLiveInkPaint.setStyle(Paint.Style.STROKE);
				mH2XLiveInkPaint.setStrokeWidth(mH2XLiveInkWidth);
				mH2XLiveInkPaint.setStrokeCap(Paint.Cap.ROUND);
				mH2XLiveInkPaint.setStrokeJoin(Paint.Join.ROUND);
				mH2XLiveInkPaint.setColor(mH2XLiveInkColor);
				mH2XLiveInkPath.reset();
				mH2XLiveInkPath.moveTo(rx,ry);
				mH2XLiveInkActive=true;
				invalidate();
			}else if(a==MotionEvent.ACTION_MOVE){
				mH2XStroke.add(p);
				mH2XLiveInkPath.lineTo(rx,ry);
				invalidate();
			}else if(a==MotionEvent.ACTION_UP || a==MotionEvent.ACTION_CANCEL){
				mH2XStroke.add(p);
				mH2XLiveInkPath.lineTo(rx,ry);
				invalidate();
				if(mH2XAnnotationListener!=null && mH2XStroke.size()>1)
					mH2XAnnotationListener.onInk(mCurrent,mH2XStroke.toArray(new PointF[mH2XStroke.size()]));
				mH2XStroke.clear();
				mH2XLiveInkPath.reset();
				mH2XLiveInkActive=false;
				invalidate();
			}
			return true;
		}
		if(a==MotionEvent.ACTION_DOWN) {
			mH2XDragStart=p;
			if(mH2XAnnotationMode==H2XAnnotationMode.HIGHLIGHT){
				mH2XLiveMarkupStart=new PointF(event.getX(),event.getY());
				mH2XLiveMarkupEnd=new PointF(event.getX(),event.getY());
				invalidate();
			}
		} else if(a==MotionEvent.ACTION_MOVE) {
			if(mH2XAnnotationMode==H2XAnnotationMode.HIGHLIGHT && mH2XLiveMarkupStart!=null){
				mH2XLiveMarkupEnd=new PointF(event.getX(),event.getY());
				invalidate();
			}
		} else if(a==MotionEvent.ACTION_UP || a==MotionEvent.ACTION_CANCEL){
			if(mH2XDragStart!=null && mH2XAnnotationListener!=null){
				if(mH2XAnnotationMode!=H2XAnnotationMode.CALLOUT) mH2XAnnotationListener.onMarkup(mCurrent,mH2XAnnotationMode,mH2XDragStart,p);
			}
			mH2XDragStart=null;
			mH2XLiveMarkupStart=null; mH2XLiveMarkupEnd=null;
			invalidate();
		}
		return true;
	}

	private Context mContext;
	private boolean mLinksEnabled = false;
	private boolean tapDisabled = false;
	private int tapPageMargin;

	private static final int MOVING_DIAGONALLY = 0;
	private static final int MOVING_LEFT       = 1;
	private static final int MOVING_RIGHT      = 2;
	private static final int MOVING_UP         = 3;
	private static final int MOVING_DOWN       = 4;

	private static final int FLING_MARGIN      = 100;
	private static final int GAP               = 20;

	private static final float MIN_SCALE        = 1.0f;
	private static final float MAX_SCALE        = 64.0f;

	private boolean mHorizontalScrolling = false;
	private boolean mH2XContinuousVertical = true;

	private PageAdapter           mAdapter;
	protected int               mCurrent;    // Adapter's index for the current view
	private boolean           mResetLayout;
	private final SparseArray<View>
				  mChildViews = new SparseArray<View>(3);
					       // Shadows the children of the adapter view
					       // but with more sensible indexing
	private final LinkedList<View>
				  mViewCache = new LinkedList<View>();
	private boolean           mUserInteracting;  // Whether the user is interacting
	private boolean           mScaling;    // Whether the user is currently pinch zooming
	private float             mScale     = 1.0f;
	private int               mXScroll;    // Scroll amounts recorded from events.
	private int               mYScroll;    // and then accounted for in onLayout
	private GestureDetector mGestureDetector;
	private ScaleGestureDetector mScaleGestureDetector;
	private Scroller    mScroller;
	private Stepper     mStepper;
	private int               mScrollerLastX;
	private int               mScrollerLastY;
	private float		  mLastScaleFocusX;
	private float		  mLastScaleFocusY;

	protected Stack<Integer> mHistory;

	public interface ViewMapper {
		void applyToView(View view);
	}

	public ReaderView(Context context) {
		super(context);
		setup(context);
	}

	public ReaderView(Context context, AttributeSet attrs) {
		super(context, attrs);
		setup(context);
	}

	public ReaderView(Context context, AttributeSet attrs, int defStyle) {
		super(context, attrs, defStyle);
		setup(context);
	}

	private void setup(Context context)
	{
		mContext = context;
		mGestureDetector = new GestureDetector(context, this);
		mGestureDetector.setOnDoubleTapListener(this);
		mScaleGestureDetector = new ScaleGestureDetector(context, this);
		mScroller = new Scroller(context);
		// Slightly lower friction than Android's legacy Scroller default so a
		// continuous PDF follows through naturally after a swipe. Paged mode still
		// uses its own page snapping/slide behaviour.
		mScroller.setFriction(android.view.ViewConfiguration.getScrollFriction()*0.78f);
		mStepper = new Stepper(this, this);
		mHistory = new Stack<Integer>();

		// Get the screen size etc to customise tap margins.
		// We calculate the size of 1 inch of the screen for tapping.
		// On some devices the dpi values returned are wrong, so we
		// sanity check it: we first restrict it so that we are never
		// less than 100 pixels (the smallest Android device screen
		// dimension I've seen is 480 pixels or so). Then we check
		// to ensure we are never more than 1/5 of the screen width.
		DisplayMetrics dm = new DisplayMetrics();
		WindowManager wm = (WindowManager) mContext.getSystemService(Context.WINDOW_SERVICE);
		wm.getDefaultDisplay().getMetrics(dm);
		tapPageMargin = (int)dm.xdpi;
		if (tapPageMargin < 100)
			tapPageMargin = 100;
		if (tapPageMargin > dm.widthPixels/5)
			tapPageMargin = dm.widthPixels/5;
	}

	public boolean popHistory() {
		if (mHistory.empty())
			return false;
		setDisplayedViewIndex(mHistory.pop());
		return true;
	}

	public void pushHistory() {
		mHistory.push(mCurrent);
	}

	public void clearHistory() {
		mHistory.clear();
	}

	public int getDisplayedViewIndex() {
		return mCurrent;
	}


	/**
	 * H2X Reader helpers. The base MuPDF ReaderView always measures a page
	 * with "fit page" semantics at mScale == 1.0. These helpers expose the
	 * two view modes used by the H2X UI without touching the rendering core.
	 */
	public void h2xFitPage() {
		mScale = 1.0f;
		mXScroll = 0;
		mYScroll = 0;
		mResetLayout = true;
		requestLayout();
	}

	public void h2xFitWidth() {
		View current = mChildViews.get(mCurrent);
		if (current == null || getWidth() <= 0 || current.getMeasuredWidth() <= 0)
			return;
		float factor = (float)getWidth() / (float)current.getMeasuredWidth();
		mScale = Math.min(Math.max(mScale * factor, MIN_SCALE), MAX_SCALE);
		mXScroll = 0;
		mYScroll = 0;
		mResetLayout = true;
		requestLayout();
	}


	public void h2xSetHorizontalScrolling(boolean horizontal) {
		mHorizontalScrolling = horizontal;
		mXScroll = 0;
		mYScroll = 0;
		mResetLayout = true;
		requestLayout();
	}

	public boolean h2xIsHorizontalScrolling() {
		return mHorizontalScrolling;
	}

	public void h2xSetContinuousVertical(boolean continuous) {
		mH2XContinuousVertical = continuous;
		mResetLayout = true;
		mXScroll = mYScroll = 0;
		requestLayout();
	}

	public boolean h2xIsContinuousVertical() {
		return !mHorizontalScrolling && mH2XContinuousVertical;
	}

	public void h2xRefreshCurrentPageInPlace() {
		View v = mChildViews.get(mCurrent);
		if (v instanceof PageView) ((PageView)v).h2xRefreshInPlace();
	}

	public void setDisplayedViewIndex(int i) {
		if (0 <= i && i < mAdapter.getCount()) {
			onMoveOffChild(mCurrent);
			mCurrent = i;
			onMoveToChild(i);
			mResetLayout = true;
			requestLayout();
		}
	}

	public void moveToNext() {
		View v = mChildViews.get(mCurrent+1);
		if (v != null)
			slideViewOntoScreen(v);
	}

	public void moveToPrevious() {
		View v = mChildViews.get(mCurrent-1);
		if (v != null)
			slideViewOntoScreen(v);
	}

	// When advancing down the page, we want to advance by about
	// 90% of a screenful. But we'd be happy to advance by between
	// 80% and 95% if it means we hit the bottom in a whole number
	// of steps.
	private int smartAdvanceAmount(int screenHeight, int max) {
		int advance = (int)(screenHeight * 0.9 + 0.5);
		int leftOver = max % advance;
		int steps = max / advance;
		if (leftOver == 0) {
			// We'll make it exactly. No adjustment
		} else if ((float)leftOver / steps <= screenHeight * 0.05) {
			// We can adjust up by less than 5% to make it exact.
			advance += (int)((float)leftOver/steps + 0.5);
		} else {
			int overshoot = advance - leftOver;
			if ((float)overshoot / steps <= screenHeight * 0.1) {
				// We can adjust down by less than 10% to make it exact.
				advance -= (int)((float)overshoot/steps + 0.5);
			}
		}
		if (advance > max)
			advance = max;
		return advance;
	}

	public void smartMoveForwards() {
		View v = mChildViews.get(mCurrent);
		if (v == null)
			return;

		// The following code works in terms of where the screen is on the views;
		// so for example, if the currentView is at (-100,-100), the visible
		// region would be at (100,100). If the previous page was (2000, 3000) in
		// size, the visible region of the previous page might be (2100 + GAP, 100)
		// (i.e. off the previous page). This is different to the way the rest of
		// the code in this file is written, but it's easier for me to think about.
		// At some point we may refactor this to fit better with the rest of the
		// code.

		// screenWidth/Height are the actual width/height of the screen. e.g. 480/800
		int screenWidth = getWidth();
		int screenHeight = getHeight();
		// We might be mid scroll; we want to calculate where we scroll to based on
		// where this scroll would end, not where we are now (to allow for people
		// bashing 'forwards' very fast.
		int remainingX = mScroller.getFinalX() - mScroller.getCurrX();
		int remainingY = mScroller.getFinalY() - mScroller.getCurrY();
		// right/bottom is in terms of pixels within the scaled document; e.g. 1000
		int top = -(v.getTop() + mYScroll + remainingY);
		int right = screenWidth -(v.getLeft() + mXScroll + remainingX);
		int bottom = screenHeight+top;
		// docWidth/Height are the width/height of the scaled document e.g. 2000x3000
		int docWidth = v.getMeasuredWidth();
		int docHeight = v.getMeasuredHeight();

		int xOffset, yOffset;
		if (bottom >= docHeight) {
			// We are flush with the bottom. Advance to next column.
			if (right + screenWidth > docWidth) {
				// No room for another column - go to next page
				View nv = mChildViews.get(mCurrent+1);
				if (nv == null) // No page to advance to
					return;
				int nextTop = -(nv.getTop() + mYScroll + remainingY);
				int nextLeft = -(nv.getLeft() + mXScroll + remainingX);
				int nextDocWidth = nv.getMeasuredWidth();
				int nextDocHeight = nv.getMeasuredHeight();

				// Allow for the next page maybe being shorter than the screen is high
				yOffset = (nextDocHeight < screenHeight ? ((nextDocHeight - screenHeight)>>1) : 0);

				if (nextDocWidth < screenWidth) {
					// Next page is too narrow to fill the screen. Scroll to the top, centred.
					xOffset = (nextDocWidth - screenWidth)>>1;
				} else {
					// Reset X back to the left hand column
					xOffset = right % screenWidth;
					// Adjust in case the previous page is less wide
					if (xOffset + screenWidth > nextDocWidth)
						xOffset = nextDocWidth - screenWidth;
				}
				xOffset -= nextLeft;
				yOffset -= nextTop;
			} else {
				// Move to top of next column
				xOffset = screenWidth;
				yOffset = screenHeight - bottom;
			}
		} else {
			// Advance by 90% of the screen height downwards (in case lines are partially cut off)
			xOffset = 0;
			yOffset = smartAdvanceAmount(screenHeight, docHeight - bottom);
		}
		mScrollerLastX = mScrollerLastY = 0;
		mScroller.startScroll(0, 0, remainingX - xOffset, remainingY - yOffset, 400);
		mStepper.prod();
	}

	public void smartMoveBackwards() {
		View v = mChildViews.get(mCurrent);
		if (v == null)
			return;

		// The following code works in terms of where the screen is on the views;
		// so for example, if the currentView is at (-100,-100), the visible
		// region would be at (100,100). If the previous page was (2000, 3000) in
		// size, the visible region of the previous page might be (2100 + GAP, 100)
		// (i.e. off the previous page). This is different to the way the rest of
		// the code in this file is written, but it's easier for me to think about.
		// At some point we may refactor this to fit better with the rest of the
		// code.

		// screenWidth/Height are the actual width/height of the screen. e.g. 480/800
		int screenWidth = getWidth();
		int screenHeight = getHeight();
		// We might be mid scroll; we want to calculate where we scroll to based on
		// where this scroll would end, not where we are now (to allow for people
		// bashing 'forwards' very fast.
		int remainingX = mScroller.getFinalX() - mScroller.getCurrX();
		int remainingY = mScroller.getFinalY() - mScroller.getCurrY();
		// left/top is in terms of pixels within the scaled document; e.g. 1000
		int left = -(v.getLeft() + mXScroll + remainingX);
		int top = -(v.getTop() + mYScroll + remainingY);
		// docWidth/Height are the width/height of the scaled document e.g. 2000x3000
		int docHeight = v.getMeasuredHeight();

		int xOffset, yOffset;
		if (top <= 0) {
			// We are flush with the top. Step back to previous column.
			if (left < screenWidth) {
				/* No room for previous column - go to previous page */
				View pv = mChildViews.get(mCurrent-1);
				if (pv == null) /* No page to advance to */
					return;
				int prevDocWidth = pv.getMeasuredWidth();
				int prevDocHeight = pv.getMeasuredHeight();

				// Allow for the next page maybe being shorter than the screen is high
				yOffset = (prevDocHeight < screenHeight ? ((prevDocHeight - screenHeight)>>1) : 0);

				int prevLeft = -(pv.getLeft() + mXScroll);
				int prevTop = -(pv.getTop() + mYScroll);
				if (prevDocWidth < screenWidth) {
					// Previous page is too narrow to fill the screen. Scroll to the bottom, centred.
					xOffset = (prevDocWidth - screenWidth)>>1;
				} else {
					// Reset X back to the right hand column
					xOffset = (left > 0 ? left % screenWidth : 0);
					if (xOffset + screenWidth > prevDocWidth)
						xOffset = prevDocWidth - screenWidth;
					while (xOffset + screenWidth*2 < prevDocWidth)
						xOffset += screenWidth;
				}
				xOffset -= prevLeft;
				yOffset -= prevTop-prevDocHeight+screenHeight;
			} else {
				// Move to bottom of previous column
				xOffset = -screenWidth;
				yOffset = docHeight - screenHeight + top;
			}
		} else {
			// Retreat by 90% of the screen height downwards (in case lines are partially cut off)
			xOffset = 0;
			yOffset = -smartAdvanceAmount(screenHeight, top);
		}
		mScrollerLastX = mScrollerLastY = 0;
		mScroller.startScroll(0, 0, remainingX - xOffset, remainingY - yOffset, 400);
		mStepper.prod();
	}

	public void resetupChildren() {
		for (int i = 0; i < mChildViews.size(); i++)
			onChildSetup(mChildViews.keyAt(i), mChildViews.valueAt(i));
	}

	public void applyToChildren(ViewMapper mapper) {
		for (int i = 0; i < mChildViews.size(); i++)
			mapper.applyToView(mChildViews.valueAt(i));
	}

	public void refresh() {
		mResetLayout = true;

		mScale = 1.0f;
		mXScroll = mYScroll = 0;

		/* All page views need recreating since both page and screen has changed size,
		 * invalidating both sizes and bitmaps. */
		mAdapter.refresh();
		int numChildren = mChildViews.size();
		for (int i = 0; i < mChildViews.size(); i++) {
			View v = mChildViews.valueAt(i);
			onNotInUse(v);
			removeViewInLayout(v);
		}
		mChildViews.clear();
		mViewCache.clear();

		requestLayout();
	}

	public void h2xRefreshPreserveViewport() {
		View cv = mChildViews.get(mCurrent);
		if (cv != null) {
			mH2XRestoreLeft = cv.getLeft() + mXScroll;
			mH2XRestoreTop = cv.getTop() + mYScroll;
			mH2XRestoreViewportAfterRefresh = true;
		}
		mResetLayout = true;
		mXScroll = mYScroll = 0;
		mAdapter.refresh();
		for (int i = 0; i < mChildViews.size(); i++) {
			View v = mChildViews.valueAt(i);
			onNotInUse(v);
			removeViewInLayout(v);
		}
		mChildViews.clear();
		mViewCache.clear();
		requestLayout();
	}

	public View getView(int i) {
		return mChildViews.get(i);
	}

	public View getDisplayedView() {
		return mChildViews.get(mCurrent);
	}

	public void run() {
		if (!mScroller.isFinished()) {
			mScroller.computeScrollOffset();
			int x = mScroller.getCurrX();
			int y = mScroller.getCurrY();
			mXScroll += x - mScrollerLastX;
			mYScroll += y - mScrollerLastY;
			mScrollerLastX = x;
			mScrollerLastY = y;
			requestLayout();
			mStepper.prod();
		}
		else if (!mUserInteracting) {
			// Continuous mode must never snap every time the stepper settles.
			// Only correct true document-edge overscroll (first/last page).
			if (h2xIsContinuousVertical()) h2xClampContinuousEdges();
			// End of an inertial scroll and the user is not interacting.
			// The layout is stable
			View v = mChildViews.get(mCurrent);
			if (v != null)
				postSettle(v);
		}
	}

	public boolean onDown(MotionEvent arg0) {
		mScroller.forceFinished(true);
		return true;
	}

	public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX,
			float velocityY) {
		if (mScaling)
			return true;

		View v = mChildViews.get(mCurrent);
		if (v != null) {
			Rect bounds = getScrollBounds(v);
			switch(directionOfTravel(velocityX, velocityY)) {
			case MOVING_LEFT:
				if (mHorizontalScrolling && bounds.left >= 0) {
					// Fling off to the left bring next view onto screen
					View vl = mChildViews.get(mCurrent+1);

					if (vl != null) {
						slideViewOntoScreen(vl);
						return true;
					}
				}
				break;
			case MOVING_UP:
				if (!mHorizontalScrolling && !h2xIsContinuousVertical() && bounds.top >= 0) {
					// Fling off to the top bring next view onto screen
					View vl = mChildViews.get(mCurrent+1);

					if (vl != null) {
						slideViewOntoScreen(vl);
						return true;
					}
				}
				break;
			case MOVING_RIGHT:
				if (mHorizontalScrolling && bounds.right <= 0) {
					// Fling off to the right bring previous view onto screen
					View vr = mChildViews.get(mCurrent-1);

					if (vr != null) {
						slideViewOntoScreen(vr);
						return true;
					}
				}
				break;
			case MOVING_DOWN:
				if (!mHorizontalScrolling && !h2xIsContinuousVertical() && bounds.bottom <= 0) {
					// Fling off to the bottom bring previous view onto screen
					View vr = mChildViews.get(mCurrent-1);

					if (vr != null) {
						slideViewOntoScreen(vr);
						return true;
					}
				}
				break;
			}
			mScrollerLastX = mScrollerLastY = 0;
			// If the page has been dragged out of bounds then we want to spring back
			// nicely. fling jumps back into bounds instantly, so we don't want to use
			// fling in that case. On the other hand, we don't want to forgo a fling
			// just because of a slightly off-angle drag taking us out of bounds other
			// than in the direction of the drag, so we test for out of bounds only
			// in the direction of travel.
			//
			// Also don't fling if out of bounds in any direction by more than fling
			// margin
			Rect expandedBounds = new Rect(bounds);
			expandedBounds.inset(-FLING_MARGIN, -FLING_MARGIN);

			if(h2xIsContinuousVertical()) {
				// Continuous reading is one long vertical document. The legacy MuPDF
				// fling bounds are the CURRENT PAGE bounds, which kills momentum as
				// soon as that page edge is reached. Give the Scroller room to travel
				// across neighbouring pages; onLayout() advances mCurrent while the
				// same fling keeps running. True document edges are clamped only when
				// the fling settles, by h2xClampContinuousEdges().
				int count=(mAdapter!=null)?mAdapter.getCount():1;
				int pageSpan=Math.max(getHeight()+GAP,1);
				long upRoom=(long)Math.max(1,count-mCurrent+1)*pageSpan;
				long downRoom=(long)Math.max(1,mCurrent+2)*pageSpan;
				int minY=(int)Math.max((long)Integer.MIN_VALUE/4,-upRoom);
				int maxY=(int)Math.min((long)Integer.MAX_VALUE/4,downRoom);

				// If the real document edges are already loaded, use their actual
				// screen positions as fling bounds. This prevents momentum from
				// travelling into a large black area beyond the final PDF page.
				View last=mChildViews.get(count-1);
				if(last!=null)minY=Math.max(minY,Math.min(0,getHeight()-last.getBottom()));
				View first=mChildViews.get(0);
				if(first!=null){
					int firstRest=first.getMeasuredHeight()<getHeight()?(getHeight()-first.getMeasuredHeight())/2:0;
					maxY=Math.min(maxY,Math.max(0,firstRest-first.getTop()));
				}
				mScroller.fling(0,0,0,(int)velocityY,0,0,minY,maxY);
				mStepper.prod();
			} else if(withinBoundsInDirectionOfTravel(bounds, velocityX, velocityY)
					&& expandedBounds.contains(0, 0)) {
				mScroller.fling(0, 0, (int)velocityX, (int)velocityY, bounds.left, bounds.right, bounds.top, bounds.bottom);
				mStepper.prod();
			}
		}

		return true;
	}

	@Override
	public boolean onDoubleTap(MotionEvent e) {
		View v = mChildViews.get(mCurrent);
		if (v == null) return true;

		if(mH2XEditMode!=H2XEditMode.NONE && mH2XEditListener!=null){
			PointF p=h2xTouchToPage(e.getX(),e.getY()); if(p!=null)mH2XEditListener.onEditTap(mCurrent,mH2XEditMode,p); return true;
		}

		if((mH2XAnnotationMode==H2XAnnotationMode.NOTE || mH2XAnnotationMode==H2XAnnotationMode.CALLOUT) && mH2XAnnotationListener!=null){
			PointF p=h2xTouchToPage(e.getX(),e.getY());
			if(p!=null){
				if(mH2XAnnotationMode==H2XAnnotationMode.CALLOUT){ PointF target=new PointF(p.x-90f,p.y+35f); mH2XAnnotationListener.onCallout(mCurrent,target,p); }
				else mH2XAnnotationListener.onNoteDoubleTap(mCurrent,p);
			}
			return true;
		}

		if (mScale > 1.05f) {
			// Second double tap = zoom all / fit page.
			h2xFitPage();
			return true;
		}

		// First double tap = zoom into the exact point touched.
		float targetScale = Math.min(2.5f, MAX_SCALE);
		float factor = targetScale / Math.max(mScale, MIN_SCALE);
		int viewFocusX = (int)e.getX() - (v.getLeft() + mXScroll);
		int viewFocusY = (int)e.getY() - (v.getTop() + mYScroll);
		mScale = targetScale;
		mXScroll += viewFocusX - Math.round(viewFocusX * factor);
		mYScroll += viewFocusY - Math.round(viewFocusY * factor);
		mResetLayout = false;
		requestLayout();
		return true;
	}

	@Override public boolean onDoubleTapEvent(MotionEvent e) { return true; }
	@Override public boolean onSingleTapConfirmed(MotionEvent e) {
		if(mH2XEditMode!=H2XEditMode.NONE && mH2XEditListener!=null){PointF p=h2xTouchToPage(e.getX(),e.getY());if(p!=null)mH2XEditListener.onEditTap(mCurrent,mH2XEditMode,p);return true;}
		if((mH2XAnnotationMode==H2XAnnotationMode.NOTE || mH2XAnnotationMode==H2XAnnotationMode.CALLOUT) && mH2XAnnotationListener!=null){
			PointF p=h2xTouchToPage(e.getX(),e.getY());
			if(p!=null)mH2XAnnotationListener.onNoteTap(mCurrent,p);
		}
		return true;
	}

	public void onLongPress(MotionEvent e) {
		if(mH2XEditMode==H2XEditMode.IMAGE && mH2XSelectedEditRect!=null && mH2XSelectedEditPage==mCurrent){PointF p=h2xTouchToPage(e.getX(),e.getY());android.graphics.RectF r=h2xSelectedEditReaderRect();if(p!=null&&r!=null&&r.contains(e.getX(),e.getY())){mH2XMovingEdit=true;mH2XEditMoveLast=p;return;}}
		if((mH2XAnnotationMode==H2XAnnotationMode.NOTE || mH2XAnnotationMode==H2XAnnotationMode.CALLOUT) && mH2XAnnotationListener!=null){
			PointF p=h2xTouchToPage(e.getX(),e.getY());
			if(p!=null){ mH2XAnnotationListener.onNoteLongPress(mCurrent,p); mH2XMovingNote=true; mH2XMoveLastPagePoint=p; }
		}
	}

	public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX,
			float distanceY) {
		if(mH2XMovingEdit&&mH2XSelectedEditRect!=null&&mH2XSelectedEditPage==mCurrent){PointF p=h2xTouchToPage(e2.getX(),e2.getY());if(p!=null&&mH2XEditMoveLast!=null){float dx=p.x-mH2XEditMoveLast.x,dy=p.y-mH2XEditMoveLast.y;mH2XSelectedEditRect.offset(dx,dy);mH2XEditMoveLast=p;invalidate();}return true;}
		if(mH2XMovingNote && mH2XSelectedNoteRect!=null && mH2XSelectedNotePage==mCurrent){
			PointF p=h2xTouchToPage(e2.getX(),e2.getY());
			if(p!=null && mH2XMoveLastPagePoint!=null){
				float dx=p.x-mH2XMoveLastPagePoint.x, dy=p.y-mH2XMoveLastPagePoint.y;
				mH2XSelectedNoteRect.offset(dx,dy); mH2XMoveLastPagePoint=p; invalidate();
			}
			return true;
		}
		PageView pageView = (PageView)getDisplayedView();
		if (!tapDisabled)
			onDocMotion();
		if (!mScaling) {
			mXScroll -= distanceX;
			mYScroll -= distanceY;
			requestLayout();
		}
		return true;
	}

	public void onShowPress(MotionEvent e) { }

	public boolean onScale(ScaleGestureDetector detector) {
		float previousScale = mScale;
		mScale = Math.min(Math.max(mScale * detector.getScaleFactor(), MIN_SCALE), MAX_SCALE);

		{
			float factor = mScale/previousScale;

			View v = mChildViews.get(mCurrent);
			if (v != null) {
				float currentFocusX = detector.getFocusX();
				float currentFocusY = detector.getFocusY();
				// Work out the focus point relative to the view top left
				int viewFocusX = (int)currentFocusX - (v.getLeft() + mXScroll);
				int viewFocusY = (int)currentFocusY - (v.getTop() + mYScroll);
				// Scroll to maintain the focus point
				mXScroll += viewFocusX - viewFocusX * factor;
				mYScroll += viewFocusY - viewFocusY * factor;

				if (mLastScaleFocusX>=0)
					mXScroll+=currentFocusX-mLastScaleFocusX;
				if (mLastScaleFocusY>=0)
					mYScroll+=currentFocusY-mLastScaleFocusY;

				mLastScaleFocusX=currentFocusX;
				mLastScaleFocusY=currentFocusY;
				requestLayout();
			}
		}
		return true;
	}

	public boolean onScaleBegin(ScaleGestureDetector detector) {
		tapDisabled = true;
		mScaling = true;
		// Ignore any scroll amounts yet to be accounted for: the
		// screen is not showing the effect of them, so they can
		// only confuse the user
		mXScroll = mYScroll = 0;
		mLastScaleFocusX = mLastScaleFocusY = -1;
		return true;
	}

	public void onScaleEnd(ScaleGestureDetector detector) {
		mScaling = false;
	}

	@Override
	public boolean onTouchEvent(MotionEvent event) {
		if(mH2XEditMode==H2XEditMode.IMAGE&&mH2XSelectedEditRect!=null&&mH2XSelectedEditPage==mCurrent){
			int ea=event.getActionMasked();
			if(mH2XMovingEdit){
				if(ea==MotionEvent.ACTION_MOVE){PointF p=h2xTouchToPage(event.getX(),event.getY());if(p!=null&&mH2XEditMoveLast!=null){float dx=p.x-mH2XEditMoveLast.x,dy=p.y-mH2XEditMoveLast.y;mH2XSelectedEditRect.offset(dx,dy);mH2XEditMoveLast=p;invalidate();}return true;}
				if(ea==MotionEvent.ACTION_UP||ea==MotionEvent.ACTION_CANCEL){mH2XMovingEdit=false;mH2XEditMoveLast=null;if(mH2XEditListener!=null)mH2XEditListener.onEditRectChanged(mH2XSelectedEditPage,mH2XSelectedEditIndex,new com.artifex.mupdf.fitz.Rect(mH2XSelectedEditRect.left,mH2XSelectedEditRect.top,mH2XSelectedEditRect.right,mH2XSelectedEditRect.bottom));return true;}
			}
			if(ea==MotionEvent.ACTION_DOWN&&h2xOnEditResizeHandle(event.getX(),event.getY())){mH2XResizingEdit=true;return true;}
			if(mH2XResizingEdit){PointF p=h2xTouchToPage(event.getX(),event.getY());if(p!=null&&(ea==MotionEvent.ACTION_MOVE||ea==MotionEvent.ACTION_UP)){mH2XSelectedEditRect.right=Math.max(mH2XSelectedEditRect.left+40f,p.x);mH2XSelectedEditRect.bottom=Math.max(mH2XSelectedEditRect.top+28f,p.y);invalidate();}if(ea==MotionEvent.ACTION_UP||ea==MotionEvent.ACTION_CANCEL){mH2XResizingEdit=false;if(mH2XEditListener!=null)mH2XEditListener.onEditRectChanged(mH2XSelectedEditPage,mH2XSelectedEditIndex,new com.artifex.mupdf.fitz.Rect(mH2XSelectedEditRect.left,mH2XSelectedEditRect.top,mH2XSelectedEditRect.right,mH2XSelectedEditRect.bottom));}return true;}
		}
		// GestureDetector stops dispatching onScroll once onLongPress fires, so handle
		// NOTE movement directly here after the long-press has armed move mode.
		if((mH2XAnnotationMode==H2XAnnotationMode.NOTE || mH2XAnnotationMode==H2XAnnotationMode.CALLOUT) && mH2XMovingNote && mH2XSelectedNoteRect!=null && mH2XSelectedNotePage==mCurrent){
			int ma=event.getActionMasked();
			if(ma==MotionEvent.ACTION_MOVE){
				PointF p=h2xTouchToPage(event.getX(),event.getY());
				if(p!=null&&mH2XMoveLastPagePoint!=null){float dx=p.x-mH2XMoveLastPagePoint.x,dy=p.y-mH2XMoveLastPagePoint.y;mH2XSelectedNoteRect.offset(dx,dy);mH2XMoveLastPagePoint=p;invalidate();}
				return true;
			}
			if(ma==MotionEvent.ACTION_UP||ma==MotionEvent.ACTION_CANCEL){
				mH2XMovingNote=false;mH2XMoveLastPagePoint=null;
				if(mH2XAnnotationListener!=null)mH2XAnnotationListener.onNoteRectChanged(mH2XSelectedNotePage,mH2XSelectedNoteIndex,new com.artifex.mupdf.fitz.Rect(mH2XSelectedNoteRect.left,mH2XSelectedNoteRect.top,mH2XSelectedNoteRect.right,mH2XSelectedNoteRect.bottom));
				return true;
			}
		}
		if((mH2XAnnotationMode==H2XAnnotationMode.NOTE || mH2XAnnotationMode==H2XAnnotationMode.CALLOUT) && mH2XSelectedNoteRect!=null){
			int aa=event.getActionMasked();
			if(aa==MotionEvent.ACTION_DOWN && h2xOnCalloutHandle(event.getX(),event.getY())){ mH2XAdjustingCallout=true; return true; }
			if(mH2XAdjustingCallout){
				PointF p=h2xTouchToPage(event.getX(),event.getY());
				if(p!=null&&(aa==MotionEvent.ACTION_MOVE||aa==MotionEvent.ACTION_UP)){mH2XSelectedCalloutTarget=new PointF(p.x,p.y);invalidate();}
				if(aa==MotionEvent.ACTION_UP||aa==MotionEvent.ACTION_CANCEL){mH2XAdjustingCallout=false;if(mH2XAnnotationListener!=null&&mH2XSelectedCalloutTarget!=null)mH2XAnnotationListener.onNoteCalloutChanged(mH2XSelectedNotePage,mH2XSelectedNoteIndex,new PointF(mH2XSelectedCalloutTarget.x,mH2XSelectedCalloutTarget.y));}
				return true;
			}
			if(aa==MotionEvent.ACTION_DOWN && h2xOnResizeHandle(event.getX(),event.getY())){ mH2XResizingNote=true; return true; }
			if(mH2XResizingNote){
				PointF p=h2xTouchToPage(event.getX(),event.getY());
				if(p!=null && (aa==MotionEvent.ACTION_MOVE || aa==MotionEvent.ACTION_UP)){
					mH2XSelectedNoteRect.right=Math.max(mH2XSelectedNoteRect.left+40f,p.x);
					mH2XSelectedNoteRect.bottom=Math.max(mH2XSelectedNoteRect.top+28f,p.y); invalidate();
				}
				if(aa==MotionEvent.ACTION_UP || aa==MotionEvent.ACTION_CANCEL){
					mH2XResizingNote=false; if(mH2XAnnotationListener!=null)mH2XAnnotationListener.onNoteRectChanged(mH2XSelectedNotePage,mH2XSelectedNoteIndex,new com.artifex.mupdf.fitz.Rect(mH2XSelectedNoteRect.left,mH2XSelectedNoteRect.top,mH2XSelectedNoteRect.right,mH2XSelectedNoteRect.bottom));
				}
				return true;
			}
		}
		if (h2xHandleAnnotationTouch(event)) return true;
		if ((event.getAction() & event.getActionMasked()) == MotionEvent.ACTION_DOWN)
		{
			tapDisabled = false;
		}

		mScaleGestureDetector.onTouchEvent(event);
		mGestureDetector.onTouchEvent(event);

		if ((event.getAction() & MotionEvent.ACTION_MASK) == MotionEvent.ACTION_DOWN) {
			mUserInteracting = true;
		}
		if ((event.getAction() & MotionEvent.ACTION_MASK) == MotionEvent.ACTION_UP) {
			mUserInteracting = false;

			View v = mChildViews.get(mCurrent);
			if (v != null) {
				if (mScroller.isFinished() && h2xIsContinuousVertical()) {
					h2xClampContinuousEdges();
				} else if (mScroller.isFinished() && !h2xIsContinuousVertical()) {
					// Paged mode snaps the page back into bounds. Continuous vertical
					// mode deliberately does not snap so the next/previous page remains
					// naturally visible during reading.
					slideViewOntoScreen(v);
				}

				if (mScroller.isFinished()) {
					// If still there is no inertial scroll in operation
					// then the layout is stable
					postSettle(v);
				}
			}
		}

		requestLayout();
		return true;
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		super.onMeasure(widthMeasureSpec, heightMeasureSpec);

		int n = getChildCount();
		for (int i = 0; i < n; i++)
			measureView(getChildAt(i));
	}

	@Override
	protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
		super.onLayout(changed, left, top, right, bottom);

		try {
			onLayout2(changed, left, top, right, bottom);
		}
		catch (java.lang.OutOfMemoryError e) {
			System.out.println("Out of memory during layout");
		}
	}

	private void onLayout2(boolean changed, int left, int top, int right,
			int bottom) {

		// "Edit mode" means when the View is being displayed in the Android GUI editor. (this class
		// is instantiated in the IDE, so we need to be a bit careful what we do).
		if (isInEditMode())
			return;

		View cv = mChildViews.get(mCurrent);
		Point cvOffset;

		if (!mResetLayout) {
			// Move to next or previous if current is sufficiently off center
			if (cv != null) {
				boolean move;
				cvOffset = subScreenSizeOffset(cv);
				// cv.getRight() may be out of date with the current scale
				// so add left to the measured width for the correct position
				if (mHorizontalScrolling)
					move = cv.getLeft() + cv.getMeasuredWidth() + cvOffset.x + GAP/2 + mXScroll < getWidth()/2;
				else
					move = cv.getTop() + cv.getMeasuredHeight() + cvOffset.y + GAP/2 + mYScroll < getHeight()/2;
				if (move && mCurrent + 1 < mAdapter.getCount()) {
					postUnsettle(cv);
					// post to invoke test for end of animation
					// where we must set hq area for the new current view
					mStepper.prod();

					onMoveOffChild(mCurrent);
					mCurrent++;
					onMoveToChild(mCurrent);
				}

				if (mHorizontalScrolling)
					move = cv.getLeft() - cvOffset.x - GAP/2 + mXScroll >= getWidth()/2;
				else
					move = cv.getTop() - cvOffset.y - GAP/2 + mYScroll >= getHeight()/2;
				if (move && mCurrent > 0) {
					postUnsettle(cv);
					// post to invoke test for end of animation
					// where we must set hq area for the new current view
					mStepper.prod();

					onMoveOffChild(mCurrent);
					mCurrent--;
					onMoveToChild(mCurrent);
				}
			}

			// Remove not needed children and hold them for reuse
			int numChildren = mChildViews.size();
			int childIndices[] = new int[numChildren];
			for (int i = 0; i < numChildren; i++)
				childIndices[i] = mChildViews.keyAt(i);

			for (int i = 0; i < numChildren; i++) {
				int ai = childIndices[i];
				int keepBefore = 1;
				int keepAfter = h2xIsContinuousVertical() ? 2 : 1;
				if (ai < mCurrent - keepBefore || ai > mCurrent + keepAfter) {
					View v = mChildViews.get(ai);
					onNotInUse(v);
					mViewCache.add(v);
					removeViewInLayout(v);
					mChildViews.remove(ai);
				}
			}
		} else {
			mResetLayout = false;
			mXScroll = mYScroll = 0;

			// Remove all children and hold them for reuse
			int numChildren = mChildViews.size();
			for (int i = 0; i < numChildren; i++) {
				View v = mChildViews.valueAt(i);
				onNotInUse(v);
				mViewCache.add(v);
				removeViewInLayout(v);
			}
			mChildViews.clear();

			// post to ensure generation of hq area
			mStepper.prod();
		}

		// Ensure current view is present
		int cvLeft, cvRight, cvTop, cvBottom;
		boolean notPresent = (mChildViews.get(mCurrent) == null);
		cv = getOrCreateChild(mCurrent);
		// When the view is sub-screen-size in either dimension we
		// offset it to center within the screen area, and to keep
		// the views spaced out
		cvOffset = subScreenSizeOffset(cv);
		if (notPresent) {
			if (mH2XRestoreViewportAfterRefresh) {
				cvLeft = mH2XRestoreLeft;
				cvTop = mH2XRestoreTop;
				mH2XRestoreViewportAfterRefresh = false;
			} else {
				cvLeft = cvOffset.x;
				// Center a short first page once when it is initially created. Never
				// recenter it from onLayout after the user has begun scrolling.
				if (h2xIsContinuousVertical() && mCurrent == 0 && cv.getMeasuredHeight() < getHeight())
					cvTop = (getHeight() - cv.getMeasuredHeight()) / 2;
				else
					cvTop = cvOffset.y;
			}
		} else {
			// Main item already present. Adjust by scroll offsets
			cvLeft = cv.getLeft() + mXScroll;
			cvTop = cv.getTop() + mYScroll;
		}
		// Scroll values have been accounted for
		mXScroll = mYScroll = 0;
		cvRight = cvLeft + cv.getMeasuredWidth();
		cvBottom = cvTop + cv.getMeasuredHeight();

		if (!mUserInteracting && mScroller.isFinished()) {
			Point corr = getCorrection(getScrollBounds(cvLeft, cvTop, cvRight, cvBottom));
			cvRight += corr.x;
			cvLeft += corr.x;
			if (!h2xIsContinuousVertical()) {
				cvTop += corr.y; cvBottom += corr.y;
			}
			// IMPORTANT: continuous vertical mode intentionally performs no vertical
			// correction from onLayout(). Doing so creates a layout -> scroll -> layout
			// feedback loop and visible jitter. Edge correction happens only after the
			// gesture/fling has finished in h2xClampContinuousEdges().
		} else if (mHorizontalScrolling && cv.getMeasuredHeight() <= getHeight()) {
			// When the current view is as small as the screen in height, clamp
			// it vertically
			Point corr = getCorrection(getScrollBounds(cvLeft, cvTop, cvRight, cvBottom));
			cvTop += corr.y;
			cvBottom += corr.y;
		} else if (!mHorizontalScrolling && cv.getMeasuredWidth() <= getWidth()) {
			// When the current view is as small as the screen in width, clamp
			// it horizontally
			Point corr = getCorrection(getScrollBounds(cvLeft, cvTop, cvRight, cvBottom));
			cvRight += corr.x;
			cvLeft += corr.x;
		}

		cv.layout(cvLeft, cvTop, cvRight, cvBottom);

		if (mCurrent + 1 < mAdapter.getCount()) {
			View rv = getOrCreateChild(mCurrent + 1);
			Point rightOffset = subScreenSizeOffset(rv);
			if (mHorizontalScrolling)
			{
				int gap = cvOffset.x + GAP + rightOffset.x;
				rv.layout(cvRight + gap,
						(cvBottom + cvTop - rv.getMeasuredHeight())/2,
						cvRight + rv.getMeasuredWidth() + gap,
						(cvBottom + cvTop + rv.getMeasuredHeight())/2);
			} else {
				int gap = cvOffset.y + GAP + rightOffset.y;
				rv.layout((cvLeft + cvRight - rv.getMeasuredWidth())/2,
						cvBottom + gap,
						(cvLeft + cvRight + rv.getMeasuredWidth())/2,
						cvBottom + gap + rv.getMeasuredHeight());
			}
		}

		// Pre-render one extra page ahead in continuous vertical mode. Base PageView
		// rendering already targets screen-fit resolution; HQ patches are requested
		// later when zoom/settle requires them, so this improves scroll latency
		// without rendering every nearby page at zoom resolution.
		if (h2xIsContinuousVertical() && mCurrent + 2 < mAdapter.getCount()) {
			View n1 = mChildViews.get(mCurrent + 1);
			if (n1 != null) {
				View n2 = getOrCreateChild(mCurrent + 2);
				Point n1Offset = subScreenSizeOffset(n1);
				Point n2Offset = subScreenSizeOffset(n2);
				int gap2 = n1Offset.y + GAP + n2Offset.y;
				n2.layout((n1.getLeft()+n1.getRight()-n2.getMeasuredWidth())/2,
					n1.getBottom()+gap2,
					(n1.getLeft()+n1.getRight()+n2.getMeasuredWidth())/2,
					n1.getBottom()+gap2+n2.getMeasuredHeight());
			}
		}


		// Keep the immediately previous page ready for a quick reverse scroll.
		if (mCurrent > 0) {
			View lv = getOrCreateChild(mCurrent - 1);
			Point leftOffset = subScreenSizeOffset(lv);
			if (mHorizontalScrolling)
			{
				int gap = leftOffset.x + GAP + cvOffset.x;
				lv.layout(cvLeft - lv.getMeasuredWidth() - gap,
						(cvBottom + cvTop - lv.getMeasuredHeight())/2,
						cvLeft - gap,
						(cvBottom + cvTop + lv.getMeasuredHeight())/2);
			} else {
				int gap = leftOffset.y + GAP + cvOffset.y;
				lv.layout((cvLeft + cvRight - lv.getMeasuredWidth())/2,
						cvTop - lv.getMeasuredHeight() - gap,
						(cvLeft + cvRight + lv.getMeasuredWidth())/2,
						cvTop - gap);
			}
		}

		invalidate();
	}

	@Override
	public Adapter getAdapter() {
		return mAdapter;
	}

	@Override
	public View getSelectedView() {
		return null;
	}

	@Override
	public void setAdapter(Adapter adapter) {
		if (mAdapter != null && mAdapter != adapter)
			mAdapter.releaseBitmaps();
		mAdapter = (PageAdapter) adapter;

		requestLayout();
	}

	@Override
	public void setSelection(int arg0) {
		throw new UnsupportedOperationException(getContext().getString(R.string.not_supported));
	}

	private View getCached() {
		if (mViewCache.size() == 0)
			return null;
		else
			return mViewCache.removeFirst();
	}

	private View getOrCreateChild(int i) {
		View v = mChildViews.get(i);
		if (v == null) {
			v = mAdapter.getView(i, getCached(), this);
			addAndMeasureChild(i, v);
			onChildSetup(i, v);
		}

		return v;
	}

	private void addAndMeasureChild(int i, View v) {
		LayoutParams params = v.getLayoutParams();
		if (params == null) {
			params = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
		}
		addViewInLayout(v, 0, params, true);
		mChildViews.append(i, v); // Record the view against its adapter index
		measureView(v);
	}

	private void measureView(View v) {
		// See what size the view wants to be
		v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);

		// Paged mode uses fit-page. Continuous vertical reading uses fit-width
		// so pages form one natural vertical strip and the following page is
		// visible immediately below the current one.
		float scale;
		if (h2xIsContinuousVertical())
			scale = (float)getWidth()/(float)v.getMeasuredWidth();
		else
			scale = Math.min((float)getWidth()/(float)v.getMeasuredWidth(),
					(float)getHeight()/(float)v.getMeasuredHeight());
		// Use the fitting values scaled by our current scale factor
		v.measure(View.MeasureSpec.EXACTLY | (int)(v.getMeasuredWidth()*scale*mScale),
				View.MeasureSpec.EXACTLY | (int)(v.getMeasuredHeight()*scale*mScale));
	}

	private Rect getScrollBounds(int left, int top, int right, int bottom) {
		int xmin = getWidth() - right;
		int xmax = -left;
		int ymin = getHeight() - bottom;
		int ymax = -top;

		// In either dimension, if view smaller than screen then
		// constrain it to be central
		if (xmin > xmax) xmin = xmax = (xmin + xmax)/2;
		if (ymin > ymax) ymin = ymax = (ymin + ymax)/2;

		return new Rect(xmin, ymin, xmax, ymax);
	}

	private Rect getScrollBounds(View v) {
		// There can be scroll amounts not yet accounted for in
		// onLayout, so add mXScroll and mYScroll to the current
		// positions when calculating the bounds.
		return getScrollBounds(v.getLeft() + mXScroll,
				v.getTop() + mYScroll,
				v.getLeft() + v.getMeasuredWidth() + mXScroll,
				v.getTop() + v.getMeasuredHeight() + mYScroll);
	}

	private Point getCorrection(Rect bounds) {
		return new Point(Math.min(Math.max(0,bounds.left),bounds.right),
				Math.min(Math.max(0,bounds.top),bounds.bottom));
	}

	// Anti ping-pong guard state (see h2xClampContinuousEdges).
	private int  mH2XLastClampDy = 0;
	private long mH2XLastClampAt = 0;

	private void h2xClampContinuousEdges(){
		if (!h2xIsContinuousVertical() || mUserInteracting || !mScroller.isFinished()) return;
		View v = mChildViews.get(mCurrent);
		if (v == null || mAdapter == null || mAdapter.getCount() == 0) return;

		int dy = 0;
		int lastIndex = mAdapter.getCount() - 1;
		View firstPage = mChildViews.get(0);
		View lastPage = mChildViews.get(lastIndex);

		// H2X fix (jitter on 1-page PDFs): when the WHOLE strip of pages is shorter
		// than the viewport (a single short page, or a few very short pages) the
		// "first page rests centered" rule and the "last page touches the bottom"
		// rule contradict each other, and the page used to be pushed back and forth
		// forever. In that case only ONE rule applies: centre the whole strip.
		boolean stripFitsViewport = firstPage != null && lastPage != null
				&& (lastPage.getBottom() - firstPage.getTop()) <= getHeight();

		if (stripFitsViewport) {
			int stripHeight = lastPage.getBottom() - firstPage.getTop();
			int targetTop = (getHeight() - stripHeight) / 2;
			dy = targetTop - firstPage.getTop();
		} else {
			// First page: prevent dragging the document downward into empty black space.
			// If the first page is shorter than the viewport, its resting position is centered.
			if (mCurrent == 0) {
				int maxTop = v.getMeasuredHeight() < getHeight()
						? (getHeight() - v.getMeasuredHeight()) / 2 : 0;
				if (v.getTop() > maxTop) dy = maxTop - v.getTop();
			}

			// Last page: use the ACTUAL final child whenever it is loaded. The
			// current-page index can still be the previous page while the last page
			// is already visible, so checking only mCurrent allowed a black tail.
			if (dy == 0 && lastPage != null && lastPage.getBottom() < getHeight())
				dy = getHeight() - lastPage.getBottom();
		}

		// Apply only a real edge correction. No page-to-page snapping.
		if (Math.abs(dy) > 2) {
			// Safety net: if this correction exactly undoes the one we applied a
			// moment ago, two rules are fighting. Stop instead of looping forever.
			long now = android.os.SystemClock.uptimeMillis();
			boolean pingPong = mH2XLastClampDy != 0
					&& Math.abs(dy + mH2XLastClampDy) <= 2
					&& now - mH2XLastClampAt < 600;
			if (pingPong) {
				mH2XLastClampDy = 0;
				return;
			}
			mH2XLastClampDy = dy;
			mH2XLastClampAt = now;
			mScrollerLastX = mScrollerLastY = 0;
			mScroller.startScroll(0, 0, 0, dy, 140);
			mStepper.prod();
		} else {
			mH2XLastClampDy = 0;
		}
	}

	private void postSettle(final View v) {
		// onSettle and onUnsettle are posted so that the calls
		// won't be executed until after the system has performed
		// layout.
		post (new Runnable() {
			public void run () {
				onSettle(v);
			}
		});
	}

	private void postUnsettle(final View v) {
		post (new Runnable() {
			public void run () {
				onUnsettle(v);
			}
		});
	}

	private void slideViewOntoScreen(View v) {
		Point corr = getCorrection(getScrollBounds(v));
		if (corr.x != 0 || corr.y != 0) {
			mScrollerLastX = mScrollerLastY = 0;
			mScroller.startScroll(0, 0, corr.x, corr.y, 400);
			mStepper.prod();
		}
	}

	private Point subScreenSizeOffset(View v) {
		int x = Math.max((getWidth() - v.getMeasuredWidth())/2, 0);
		int y = h2xIsContinuousVertical() ? 0 : Math.max((getHeight() - v.getMeasuredHeight())/2, 0);
		return new Point(x, y);
	}

	private static int directionOfTravel(float vx, float vy) {
		if (Math.abs(vx) > 2 * Math.abs(vy))
			return (vx > 0) ? MOVING_RIGHT : MOVING_LEFT;
		else if (Math.abs(vy) > 2 * Math.abs(vx))
			return (vy > 0) ? MOVING_DOWN : MOVING_UP;
		else
			return MOVING_DIAGONALLY;
	}

	private static boolean withinBoundsInDirectionOfTravel(Rect bounds, float vx, float vy) {
		switch (directionOfTravel(vx, vy)) {
		case MOVING_DIAGONALLY: return bounds.contains(0, 0);
		case MOVING_LEFT: return bounds.left <= 0;
		case MOVING_RIGHT: return bounds.right >= 0;
		case MOVING_UP: return bounds.top <= 0;
		case MOVING_DOWN: return bounds.bottom >= 0;
		default: throw new NoSuchElementException();
		}
	}

	@Override
	protected void dispatchDraw(Canvas canvas) {
		super.dispatchDraw(canvas);
		if(mH2XLiveInkActive && !mH2XLiveInkPath.isEmpty())
			canvas.drawPath(mH2XLiveInkPath,mH2XLiveInkPaint);
		if(mH2XLiveMarkupStart!=null && mH2XLiveMarkupEnd!=null){
			float l=Math.min(mH2XLiveMarkupStart.x,mH2XLiveMarkupEnd.x), r=Math.max(mH2XLiveMarkupStart.x,mH2XLiveMarkupEnd.x);
			float t=Math.min(mH2XLiveMarkupStart.y,mH2XLiveMarkupEnd.y), b=Math.max(mH2XLiveMarkupStart.y,mH2XLiveMarkupEnd.y);
			if(r-l>1f && b-t>1f) canvas.drawRect(l,t,r,b,mH2XLiveMarkupPaint);
		}
		android.graphics.RectF sr=h2xSelectedNoteReaderRect();
		if(sr!=null){
			mH2XSelectionPaint.setStyle(Paint.Style.STROKE); mH2XSelectionPaint.setStrokeWidth(2f*getResources().getDisplayMetrics().density); mH2XSelectionPaint.setColor(0xFFFF6A00);
			canvas.drawRect(sr,mH2XSelectionPaint);
			mH2XHandlePaint.setStyle(Paint.Style.FILL); mH2XHandlePaint.setColor(0xFFFFFFFF);
			float rr=7f*getResources().getDisplayMetrics().density; canvas.drawCircle(sr.right,sr.bottom,rr,mH2XHandlePaint);
			mH2XSelectionPaint.setStrokeWidth(2f*getResources().getDisplayMetrics().density); canvas.drawCircle(sr.right,sr.bottom,rr,mH2XSelectionPaint);
			PointF cp=h2xSelectedCalloutReaderPoint();
			if(cp!=null){
				float edgeX=cp.x<sr.left?sr.left:(cp.x>sr.right?sr.right:Math.max(sr.left,Math.min(sr.right,cp.x)));
				float edgeY=Math.max(sr.top,Math.min(sr.bottom,cp.y));
				canvas.drawLine(edgeX,edgeY,cp.x,cp.y,mH2XSelectionPaint);
				canvas.drawCircle(cp.x,cp.y,rr,mH2XHandlePaint);canvas.drawCircle(cp.x,cp.y,rr,mH2XSelectionPaint);
			}
		}
		android.graphics.RectF er=h2xSelectedEditReaderRect();
		if(er!=null){mH2XSelectionPaint.setStyle(Paint.Style.STROKE);mH2XSelectionPaint.setStrokeWidth(2f*getResources().getDisplayMetrics().density);mH2XSelectionPaint.setColor(0xFFFF6A00);canvas.drawRect(er,mH2XSelectionPaint);mH2XHandlePaint.setStyle(Paint.Style.FILL);mH2XHandlePaint.setColor(0xFFFFFFFF);float rr=7f*getResources().getDisplayMetrics().density;canvas.drawCircle(er.right,er.bottom,rr,mH2XHandlePaint);canvas.drawCircle(er.right,er.bottom,rr,mH2XSelectionPaint);}
	}

	protected void onTapMainDocArea() {}
	protected void onDocMotion() {}

	public void setLinksEnabled(boolean b) {
		mLinksEnabled = b;
		resetupChildren();
		invalidate();
	}

	public boolean onSingleTapUp(MotionEvent e) {
		Link link = null;
		if (!tapDisabled) {
			PageView pageView = (PageView) getDisplayedView();
			if (mLinksEnabled && pageView != null) {
				int page = pageView.hitLink(e.getX(), e.getY());
				if (page > 0) {
					pushHistory();
					setDisplayedViewIndex(page);
				} else {
					onTapMainDocArea();
				}
			} else if (e.getX() < tapPageMargin) {
				smartMoveBackwards();
			} else if (e.getX() > super.getWidth() - tapPageMargin) {
				smartMoveForwards();
			} else if (e.getY() < tapPageMargin) {
				smartMoveBackwards();
			} else if (e.getY() > super.getHeight() - tapPageMargin) {
				smartMoveForwards();
			} else {
				onTapMainDocArea();
			}
		}
		return true;
	}

	protected void onChildSetup(int i, View v) {
		if (SearchTaskResult.get() != null
				&& SearchTaskResult.get().pageNumber == i)
			((PageView) v).setSearchBoxes(SearchTaskResult.get().searchBoxes);
		else
			((PageView) v).setSearchBoxes(null);

		((PageView) v).setLinkHighlighting(mLinksEnabled);
	}

	protected void onMoveToChild(int i) {
		if (SearchTaskResult.get() != null
				&& SearchTaskResult.get().pageNumber != i) {
			SearchTaskResult.set(null);
			resetupChildren();
		}
	}

	protected void onMoveOffChild(int i) {
	}

	protected void onSettle(View v) {
		// When the layout has settled ask the page to render
		// in HQ
		((PageView) v).updateHq();
	}

	protected void onUnsettle(View v) {
		// When something changes making the previous settled view
		// no longer appropriate, tell the page to remove HQ
		((PageView) v).removeHq();
	}

	protected void onNotInUse(View v) {
		((PageView) v).releaseResources();
	}
}
