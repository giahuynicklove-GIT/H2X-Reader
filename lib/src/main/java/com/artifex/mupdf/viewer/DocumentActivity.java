package com.artifex.mupdf.viewer;

import com.artifex.mupdf.fitz.SeekableInputStream;
import com.artifex.mupdf.fitz.PDFAnnotation;
import com.artifex.mupdf.fitz.PDFWidget;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface.OnCancelListener;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Paint;
import android.graphics.Canvas;
import android.graphics.PointF;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RectShape;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem.OnMenuItemClickListener;
import android.view.MenuItem;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.Animation;
import android.view.animation.TranslateAnimation;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.PopupWindow;
import android.widget.RelativeLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.widget.ViewAnimator;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class DocumentActivity extends Activity
{
	private final String APP = "MuPDF";

	/* The core rendering instance */
	enum TopBarMode {Main, Search, More};

	private final float EXCLUSION_HEIGHT_FACTOR = 2.0f;

	private final int    OUTLINE_REQUEST=0;
	private MuPDFCore    core;
	private String       mDocTitle;
	private String       mDocKey;
	private ReaderView   mDocView;
	private View         mButtonsView;
	private boolean      mButtonsVisible;
	private EditText     mPasswordView;
	private TextView     mDocNameView;
	private PopupWindow mH2XToolHintPopup;
	private Toast mH2XTransientToast;
	private SeekBar      mPageSlider;
	private int          mPageSliderRes;
	private TextView     mPageNumberView;
	private ImageButton  mSearchButton;
	private ImageButton  mOutlineButton;
	private ViewAnimator mTopBarSwitcher;
	private LinearLayout mTopBar;
	private LinearLayout mActionBar;
	private LinearLayout mSearchBar;
	private LinearLayout mBottomBar;
	private ImageButton  mLinkButton;
	private TopBarMode   mTopBarMode = TopBarMode.Main;
	private ImageButton  mSearchBack;
	private ImageButton  mSearchFwd;
	private ImageButton  mSearchClose;
	private EditText     mSearchText;
	private SearchTask   mSearchTask;
	private H2XOcrEngine mH2XOcrEngine;
	private static final String H2X_OCR_PREFS="h2x_ocr_cache_v1";
	private AlertDialog.Builder mAlertBuilder;
	private boolean    mLinkHighlight = false;
	private final Handler mHandler = new Handler();
	private boolean mAlertsActive= false;
	private AlertDialog mAlertDialog;
	private ArrayList<OutlineActivity.Item> mFlatOutline;
	private boolean mReturnToLibraryActivity = false;
	private View mBackButton;
	private ImageButton mBookmarkButton;
	private ImageButton mMoreButton;
	private View mAnnotationAction;
	private View mEditAction;
	private View mMoreAction;
	private View mEditBar;
	private ReaderView.H2XEditMode mH2XEditMode = ReaderView.H2XEditMode.NONE;
	private static final int H2X_PICK_ADD_IMAGE_REQUEST=7010, H2X_PICK_REPLACE_IMAGE_REQUEST=7011, H2X_MERGE_PDF_REQUEST=7020, H2X_EXPORT_PAGES_REQUEST=7021, H2X_SIGNATURE_IMAGE_REQUEST=7022;
	private byte[] mPendingEditImageBytes=null;
	private int mPendingImagePage=-1; private PointF mPendingImagePoint=null;
	private MuPDFCore.H2XImageBlockInfo mSelectedEditImage=null; private int mSelectedEditImagePage=-1;
	private int mPendingExportFrom=-1,mPendingExportTo=-1;
	private boolean mPresentationMode = false;
	private static final int H2X_SAVE_AS_REQUEST = 7004;
	private ReaderView.H2XAnnotationMode mH2XAnnotationMode = ReaderView.H2XAnnotationMode.NONE;
	private float[] mH2XAnnotationColor = new float[]{1.0f,0.42f,0.0f};
	private Uri mSourceUri;
	private boolean mExitAfterSave = false;
	private View mAnnotationBar;
	private int mAnnotationSessionEdits = 0;
	
	private String mNoteFontName = "Helvetica";
	private float mNoteFontSize = 14f;
	private boolean mNoteBold = false;
	private boolean mNoteItalic = false;
	private float[] mNoteTextColor = new float[]{1f,1f,1f};
	private float[] mNoteBackgroundColor = new float[]{1f,.42f,0f}; // default H2X orange
	private int mNoteAlignment = 0; // 0 left, 1 center, 2 right
	private int mSelectedNotePage=-1,mSelectedNoteIndex=-1;
	private MuPDFCore.H2XFreeTextInfo mSelectedNoteInfo=null;
	private PopupWindow mNotePropertyPopup=null;
	private View mToolOptionBar,mPenOptions,mHighlightOptions,mUnderlineOptions,mStrikeOptions,mTextOptions,mTopUndo,mTopRedo,mTopSave;
	private float[] mPenColor=new float[]{1f,.42f,0f},mHighlightColor=new float[]{1f,.82f,.12f},mUnderlineColor=new float[]{1f,.42f,0f},mStrikeColor=new float[]{1f,.18f,.18f};
	private float mPenWidth=2.2f,mHighlightOpacity=.45f,mUnderlineWidth=1.5f,mStrikeWidth=1.5f;

	protected int mDisplayDPI;
	private int mLayoutEM = 10;
	private int mLayoutW = 312;
	private int mLayoutH = 504;

	protected Insets systemInsets = Insets.NONE;

	protected View mLayoutButton;
	protected PopupMenu mLayoutPopupMenu;

	private String toHex(byte[] digest) {
		StringBuilder builder = new StringBuilder(2 * digest.length);
		for (byte b : digest)
			builder.append(String.format("%02x", b));
		return builder.toString();
	}

        private MuPDFCore openBuffer(byte buffer[], String magic)
        {
                try
                {
                        core = new MuPDFCore(buffer, magic);
                }
                catch (Exception e)
                {
                        Log.e(APP, "Error opening document buffer: " + e);
                        return null;
                }
                return core;
	}

	private MuPDFCore openStream(SeekableInputStream stm, String magic)
	{
		try
		{
			core = new MuPDFCore(stm, magic);
		}
		catch (Exception e)
		{
			Log.e(APP, "Error opening document stream: " + e);
			return null;
		}
		return core;
	}

	private MuPDFCore openCore(Uri uri, long size, String mimetype) throws IOException {
		ContentResolver cr = getContentResolver();

		Log.i(APP, "Opening document " + uri);

		InputStream is = cr.openInputStream(uri);
		byte[] buf = null;
		int used = -1;
		try {
			final int limit = 8 * 1024 * 1024;
			if (size < 0) { // size is unknown
				buf = new byte[limit];
				used = is.read(buf);
				boolean atEOF = is.read() == -1;
				if (used < 0 || (used == limit && !atEOF)) // no or partial data
					buf = null;
			} else if (size <= limit) { // size is known and below limit
				buf = new byte[(int) size];
				used = is.read(buf);
				if (used < 0 || used < size) // no or partial data
					buf = null;
			}
			if (buf != null && buf.length != used) {
				byte[] newbuf = new byte[used];
				System.arraycopy(buf, 0, newbuf, 0, used);
				buf = newbuf;
			}
		} catch (OutOfMemoryError e) {
			buf = null;
		} finally {
			is.close();
		}

		if (buf != null) {
			Log.i(APP, "  Opening document from memory buffer of size " + buf.length);
			return openBuffer(buf, mimetype);
		} else {
			Log.i(APP, "  Opening document from stream");
			return openStream(new ContentInputStream(cr, uri, size), mimetype);
		}
	}

	private void showCannotOpenDialog(String reason) {
		Resources res = getResources();
		AlertDialog alert = mAlertBuilder.create();
		setTitle(String.format(Locale.ROOT, res.getString(R.string.cannot_open_document_Reason), reason));
		alert.setButton(AlertDialog.BUTTON_POSITIVE, getString(R.string.dismiss),
				new DialogInterface.OnClickListener() {
					public void onClick(DialogInterface dialog, int which) {
						finish();
					}
				});
		alert.show();
	}

	/** Called when the activity is first created. */
	@Override
	public void onCreate(final Bundle savedInstanceState)
	{
		super.onCreate(savedInstanceState);

		requestWindowFeature(Window.FEATURE_NO_TITLE);
		getWindow().setStatusBarColor(Color.rgb(8, 9, 10));
		getWindow().setNavigationBarColor(Color.rgb(8, 9, 10));

		DisplayMetrics metrics = new DisplayMetrics();
		getWindowManager().getDefaultDisplay().getMetrics(metrics);
		mDisplayDPI = (int)metrics.densityDpi;

		mAlertBuilder = new AlertDialog.Builder(this);

		if (core == null) {
			if (savedInstanceState != null && savedInstanceState.containsKey("DocTitle")) {
				mDocTitle = savedInstanceState.getString("DocTitle");
			}
		}
		if (core == null) {
			Intent intent = getIntent();
			SeekableInputStream file;

			mReturnToLibraryActivity = intent.getIntExtra(getComponentName().getPackageName() + ".ReturnToLibraryActivity", 0) != 0;

			if (Intent.ACTION_VIEW.equals(intent.getAction())) {
				Uri uri = intent.getData();
				mSourceUri = uri;
				String mimetype = getIntent().getType();

				if (uri == null)  {
					showCannotOpenDialog("No document uri to open");
					return;
				}

				mDocKey = uri.toString();

				Log.i(APP, "OPEN URI " + uri.toString());
				Log.i(APP, "  MAGIC (Intent) " + mimetype);

				mDocTitle = null;
				long size = -1;
				Cursor cursor = null;

				try {
					cursor = getContentResolver().query(uri, null, null, null, null);
					if (cursor != null && cursor.moveToFirst()) {
						int idx;

						idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
						if (idx >= 0 && cursor.getType(idx) == Cursor.FIELD_TYPE_STRING)
							mDocTitle = cursor.getString(idx);

						idx = cursor.getColumnIndex(OpenableColumns.SIZE);
						if (idx >= 0 && cursor.getType(idx) == Cursor.FIELD_TYPE_INTEGER)
							size = cursor.getLong(idx);

						if (size == 0)
							size = -1;
					}
				} catch (Exception x) {
					// Ignore any exception and depend on default values for title
					// and size (unless one was decoded
				} finally {
					if (cursor != null)
						cursor.close();
				}

				Log.i(APP, "  NAME " + mDocTitle);
				Log.i(APP, "  SIZE " + size);

				if (mimetype == null || mimetype.equals("application/octet-stream")) {
					mimetype = getContentResolver().getType(uri);
					Log.i(APP, "  MAGIC (Resolved) " + mimetype);
				}
				if (mimetype == null || mimetype.equals("application/octet-stream")) {
					mimetype = mDocTitle;
					Log.i(APP, "  MAGIC (Filename) " + mimetype);
				}

				try {
					core = openCore(uri, size, mimetype);
					SearchTaskResult.set(null);
				} catch (Exception x) {
					showCannotOpenDialog(x.toString());
					return;
				}
			}
			if (core != null && core.needsPassword()) {
				requestPassword(savedInstanceState);
				return;
			}
			if (core != null && core.countPages() == 0)
			{
				core = null;
			}
		}
		if (core == null)
		{
			AlertDialog alert = mAlertBuilder.create();
			alert.setTitle(R.string.cannot_open_document);
			alert.setButton(AlertDialog.BUTTON_POSITIVE, getString(R.string.dismiss),
					new DialogInterface.OnClickListener() {
						public void onClick(DialogInterface dialog, int which) {
							finish();
						}
					});
			alert.setOnCancelListener(new OnCancelListener() {
				@Override
				public void onCancel(DialogInterface dialog) {
					finish();
				}
			});
			alert.show();
			return;
		}

		core.h2xEnableJournal();
		createUI(savedInstanceState);
	}

	public void requestPassword(final Bundle savedInstanceState) {
		mPasswordView = new EditText(this);
		mPasswordView.setInputType(EditorInfo.TYPE_TEXT_VARIATION_PASSWORD);
		mPasswordView.setTransformationMethod(new PasswordTransformationMethod());

		AlertDialog alert = mAlertBuilder.create();
		alert.setTitle(R.string.enter_password);
		alert.setView(mPasswordView);
		alert.setButton(AlertDialog.BUTTON_POSITIVE, getString(R.string.okay),
				new DialogInterface.OnClickListener() {
					public void onClick(DialogInterface dialog, int which) {
						if (core.authenticatePassword(mPasswordView.getText().toString())) {
							createUI(savedInstanceState);
						} else {
							requestPassword(savedInstanceState);
						}
					}
				});
		alert.setButton(AlertDialog.BUTTON_NEGATIVE, getString(R.string.cancel),
				new DialogInterface.OnClickListener() {

			public void onClick(DialogInterface dialog, int which) {
				finish();
			}
		});
		alert.show();
	}

	public void relayoutDocument() {
		int loc = core.layout(mDocView.mCurrent, mLayoutW, mLayoutH, mLayoutEM);
		mFlatOutline = null;
		mDocView.mHistory.clear();
		mDocView.refresh();
		mDocView.setDisplayedViewIndex(loc);
	}

	protected void applyInsets(WindowInsets windowInsets) {
		systemInsets = Insets.NONE;
		Insets systemBarInsets = windowInsets.getInsets(WindowInsets.Type.systemBars());
		systemInsets = Insets.max(systemInsets, systemBarInsets);
		Insets cutoutInsets = windowInsets.getInsets(WindowInsets.Type.displayCutout());
		systemInsets = Insets.max(systemInsets, cutoutInsets);
		mTopBar.setPadding(0, systemInsets.top, 0, 0);
		mBottomBar.setPadding(0, 0, 0, systemInsets.bottom);
	}

	public void createUI(Bundle savedInstanceState) {
		if (core == null)
			return;

		// Now create the UI.
		// First create the document view
		mDocView = new ReaderView(this) {
			@Override
			protected void onMoveToChild(int i) {
				if (core == null)
					return;

				mPageNumberView.setText(String.format(Locale.ROOT, "%d / %d", i + 1, core.countPages()));
				mPageSlider.setMax((core.countPages() - 1) * mPageSliderRes);
				mPageSlider.setProgress(i * mPageSliderRes);
				updateBookmarkTint(i);
				super.onMoveToChild(i);
			}

			@Override
			protected void onTapMainDocArea() {
				if (mPresentationMode) return; // Presentation: no toolbars; only Back leaves it.
				if (!mButtonsVisible) {
					showButtons();
				} else if (mH2XAnnotationMode == ReaderView.H2XAnnotationMode.NONE && mH2XEditMode == ReaderView.H2XEditMode.NONE) {
					if (mTopBarMode == TopBarMode.Main) hideButtons();
				}
			}

			@Override
			protected void onDocMotion() {
				// Keep navigation/edit controls visible while scrolling or pinch-zooming.
				// Losing the top bar here made users unable to return/finish annotation mode.
				if (mPresentationMode) return; // swiping slides must never pop the UI back
				if (!mButtonsVisible) showButtons();
			}

			@Override
			public void onSizeChanged(int w, int h, int oldw, int oldh) {
				if (core.isReflowable()) {
					mLayoutW = w * 72 / mDisplayDPI;
					mLayoutH = h * 72 / mDisplayDPI;
					relayoutDocument();
				} else {
					refresh();
				}
			}
		};
		mDocView.setAdapter(new PageAdapter(this, core));
		mDocView.h2xSetHorizontalScrolling(false);
		mDocView.h2xSetContinuousVertical(true);
		mDocView.post(() -> mDocView.h2xFitWidth());

		mDocView.h2xSetAnnotationListener(new ReaderView.H2XAnnotationListener() {
			@Override public void onInk(int page, PointF[] points) { h2xAfterAnnotation(core.h2xAddInk(page,points,mPenColor,mPenWidth)); }
			@Override public void onMarkup(int page, ReaderView.H2XAnnotationMode mode, PointF start, PointF end) {
				int type=PDFAnnotation.TYPE_HIGHLIGHT; float[] c=mHighlightColor; float opacity=mHighlightOpacity; float width=1f;
				if(mode==ReaderView.H2XAnnotationMode.UNDERLINE){type=PDFAnnotation.TYPE_UNDERLINE;c=mUnderlineColor;opacity=.95f;width=mUnderlineWidth;}
				else if(mode==ReaderView.H2XAnnotationMode.STRIKEOUT){type=PDFAnnotation.TYPE_STRIKE_OUT;c=mStrikeColor;opacity=.95f;width=mStrikeWidth;}
				h2xAfterAnnotation(core.h2xAddMarkup(page,start,end,type,c,opacity,width));
			}
			@Override public void onNote(int page, PointF point) { showNoteDialog(page,point); }
			@Override public void onNoteDoubleTap(int page, PointF point) { h2xHandleNoteDoubleTap(page,point); }
			@Override public void onCallout(int page, PointF target, PointF boxPoint) { MuPDFCore.H2XFreeTextInfo hit=core.h2xFindFreeTextAt(page,boxPoint);if(hit!=null){h2xSelectNote(page,hit);showNotePropertyPopup();}else{h2xClearNoteSelection();showCalloutDialog(page,target,boxPoint);} }
			@Override public void onNoteTap(int page, PointF point) { h2xHandleNoteTap(page,point); }
			@Override public void onNoteLongPress(int page, PointF point) { h2xHandleNoteLongPress(page,point); }
			@Override public void onNoteRectChanged(int page,int annotIndex,com.artifex.mupdf.fitz.Rect rect) { h2xCommitNoteRect(page,annotIndex,rect); }
			@Override public void onNoteCalloutChanged(int page,int annotIndex,PointF target) { if(core.h2xUpdateFreeTextCalloutTarget(page,annotIndex,new com.artifex.mupdf.fitz.Point(target.x,target.y))){h2xAfterAnnotation(true);MuPDFCore.H2XFreeTextInfo u=core.h2xGetFreeText(page,annotIndex);if(u!=null)h2xSelectNote(page,u);} }
		});

		mDocView.h2xSetEditListener(new ReaderView.H2XEditListener(){public void onEditTap(int page,ReaderView.H2XEditMode mode,PointF point){h2xHandleEditTap(page,mode,point);}public void onEditRectChanged(int page,int annotIndex,com.artifex.mupdf.fitz.Rect rect){if(core.h2xUpdateImageStampRect(page,annotIndex,rect)){mDocView.h2xRefreshPreserveViewport();MuPDFCore.H2XImageStampInfo si=core.h2xFindImageStampAt(page,new PointF((rect.x0+rect.x1)/2f,(rect.y0+rect.y1)/2f));if(si!=null)mDocView.h2xSetSelectedEditObject(page,si.index,si.rect);}}});

		mSearchTask = new SearchTask(this, core) {
			@Override
			protected void onTextFound(SearchTaskResult result) {
				SearchTaskResult.set(result);
				// Ask the ReaderView to move to the resulting page
				mDocView.setDisplayedViewIndex(result.pageNumber);
				// Make the ReaderView act on the change to SearchTaskResult
				// via overridden onChildSetup method.
				mDocView.resetupChildren();
			}
		};

		// Make the buttons overlay, and store all its
		// controls in variables
		makeButtonsView();

		// Set up the page slider
		int smax = Math.max(core.countPages()-1,1);
		mPageSliderRes = ((10 + smax - 1)/smax) * 2;

		// Set the file-name text
		String docTitle = core.getTitle();
		if (docTitle != null)
			mDocNameView.setText(docTitle);
		else
			mDocNameView.setText(mDocTitle);

		// Activate the seekbar
		mPageSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			public void onStopTrackingTouch(SeekBar seekBar) {
				mDocView.pushHistory();
				mDocView.setDisplayedViewIndex((seekBar.getProgress()+mPageSliderRes/2)/mPageSliderRes);
			}

			public void onStartTrackingTouch(SeekBar seekBar) {}

			public void onProgressChanged(SeekBar seekBar, int progress,
					boolean fromUser) {
				updatePageNumView((progress+mPageSliderRes/2)/mPageSliderRes);
			}
		});

		// Activate the search-preparing button
		mSearchButton.setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) {
				searchModeOn();
			}
		});

		mSearchClose.setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) {
				searchModeOff();
			}
		});

		// Search invoking buttons are disabled while there is no text specified
		mSearchBack.setEnabled(false);
		mSearchFwd.setEnabled(false);
		mSearchBack.setAlpha(0.45f);
		mSearchFwd.setAlpha(0.45f);

		// React to interaction with the text widget
		mSearchText.addTextChangedListener(new TextWatcher() {

			public void afterTextChanged(Editable s) {
				boolean haveText = s.toString().length() > 0;
				setButtonEnabled(mSearchBack, haveText);
				setButtonEnabled(mSearchFwd, haveText);

				// Remove any previous search results
				if (SearchTaskResult.get() != null && !mSearchText.getText().toString().equals(SearchTaskResult.get().txt)) {
					SearchTaskResult.set(null);
					mDocView.resetupChildren();
				}
			}
			public void beforeTextChanged(CharSequence s, int start, int count,
					int after) {}
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {}
		});

		//React to Done button on keyboard
		mSearchText.setOnEditorActionListener(new TextView.OnEditorActionListener() {
			public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
				if (actionId == EditorInfo.IME_ACTION_DONE)
					search(1);
				return false;
			}
		});

		mSearchText.setOnKeyListener(new View.OnKeyListener() {
			public boolean onKey(View v, int keyCode, KeyEvent event) {
				if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_ENTER)
					search(1);
				return false;
			}
		});

		// Activate search invoking buttons
		mSearchBack.setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) {
				search(-1);
			}
		});
		mSearchFwd.setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) {
				search(1);
			}
		});

		// PDF hyperlinks stay active directly on the page. In H2X Reader v0.3.2
		// the former link/page action becomes a real thumbnail navigator.
		mDocView.setLinksEnabled(true);
		mLinkButton.setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) { showPageManager(); }
		});

		if (mBackButton != null) mBackButton.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
			if(mH2XEditMode!=ReaderView.H2XEditMode.NONE || (mEditBar!=null && mEditBar.getVisibility()==View.VISIBLE)) closeEditToolbar();
			else if(mH2XAnnotationMode!=ReaderView.H2XAnnotationMode.NONE || (mAnnotationBar!=null && mAnnotationBar.getVisibility()==View.VISIBLE)) confirmLeaveAnnotationMode();
			else requestDocumentExit();
		} });
		if (mBookmarkButton != null) mBookmarkButton.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { toggleBookmark(); } });
		if (mAnnotationAction != null) mAnnotationAction.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { H2XAuthUi.requireAdvanced(DocumentActivity.this, () -> enterAnnotationToolbar()); } });
		if (mEditAction != null) mEditAction.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { H2XAuthUi.requireAdvanced(DocumentActivity.this, () -> enterEditToolbar()); } });
		View.OnClickListener moreListener = new View.OnClickListener() { public void onClick(View v) { showH2XMoreMenu(v); } };
		if (mMoreButton != null) mMoreButton.setOnClickListener(moreListener);
		if (mMoreAction != null) mMoreAction.setOnClickListener(moreListener);

		if (core.isReflowable()) {
			mLayoutButton.setVisibility(View.VISIBLE);
			mLayoutPopupMenu = new PopupMenu(this, mLayoutButton);
			mLayoutPopupMenu.getMenuInflater().inflate(R.menu.layout_menu, mLayoutPopupMenu.getMenu());
			mLayoutPopupMenu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
				public boolean onMenuItemClick(MenuItem item) {
					float oldLayoutEM = mLayoutEM;
					int id = item.getItemId();
					if (id == R.id.action_layout_6pt) mLayoutEM = 6;
					else if (id == R.id.action_layout_7pt) mLayoutEM = 7;
					else if (id == R.id.action_layout_8pt) mLayoutEM = 8;
					else if (id == R.id.action_layout_9pt) mLayoutEM = 9;
					else if (id == R.id.action_layout_10pt) mLayoutEM = 10;
					else if (id == R.id.action_layout_11pt) mLayoutEM = 11;
					else if (id == R.id.action_layout_12pt) mLayoutEM = 12;
					else if (id == R.id.action_layout_13pt) mLayoutEM = 13;
					else if (id == R.id.action_layout_14pt) mLayoutEM = 14;
					else if (id == R.id.action_layout_15pt) mLayoutEM = 15;
					else if (id == R.id.action_layout_16pt) mLayoutEM = 16;
					if (oldLayoutEM != mLayoutEM)
						relayoutDocument();
					return true;
				}
			});
			mLayoutButton.setOnClickListener(new View.OnClickListener() {
				public void onClick(View v) {
					mLayoutPopupMenu.show();
				}
			});
		}

		mOutlineButton.setVisibility(View.VISIBLE);
		mOutlineButton.setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) {
				if (!core.hasOutline()) {
					new AlertDialog.Builder(DocumentActivity.this).setTitle("Mục lục").setMessage("Tài liệu này không có mục lục được nhúng trong PDF.").setPositiveButton("Đóng",null).show();
					return;
				}
				boolean outlineTruncated = false;
				if (mFlatOutline == null) {
					mFlatOutline = core.getOutline();
					outlineTruncated = core.wasOutlineTruncated();
				}
				if (mFlatOutline == null || mFlatOutline.isEmpty()) {
					new AlertDialog.Builder(DocumentActivity.this).setTitle("Mục lục").setMessage("Tài liệu này không có mục lục được nhúng trong PDF.").setPositiveButton("Đóng",null).show();
					return;
				}
				Intent intent = new Intent(DocumentActivity.this, OutlineActivity.class);
				Bundle bundle = new Bundle();
				bundle.putInt("POSITION", mDocView.getDisplayedViewIndex());
				bundle.putSerializable("OUTLINE", mFlatOutline);
				intent.putExtra("PALLETBUNDLE", Pallet.sendBundle(bundle));
				startActivityForResult(intent, OUTLINE_REQUEST);
				if (outlineTruncated)
					new AlertDialog.Builder(DocumentActivity.this).setTitle("Mục lục").setMessage("Mục lục quá dài nên H2X Reader đã rút gọn danh sách.").setPositiveButton("OK",null).show();
			}
		});

		// Reenstate last state if it was recorded
		SharedPreferences prefs = getPreferences(Context.MODE_PRIVATE);
		mDocView.setDisplayedViewIndex(prefs.getInt("page"+mDocKey, 0));

		if (savedInstanceState == null || !savedInstanceState.getBoolean("ButtonsHidden", false))
			showButtons();

		if(savedInstanceState != null && savedInstanceState.getBoolean("SearchMode", false))
			searchModeOn();

		mTopBar.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
			public WindowInsets onApplyWindowInsets(View v, WindowInsets windowInsets)
			{
				applyInsets(windowInsets);
				return WindowInsets.CONSUMED;
			}
		});

		if (Build.VERSION.SDK_INT >= 29)
			mBottomBar.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
				public void onLayoutChange(View v, int left, int top, int right, int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) {
					View parent = (View) v.getParent();
					android.graphics.Rect exclusion;

					exclusion = new android.graphics.Rect(0, 0, v.getWidth(), v.getHeight());
					v.setSystemGestureExclusionRects(Collections.singletonList(exclusion));

					int extended_top = parent.getHeight() - (int) (EXCLUSION_HEIGHT_FACTOR * v.getHeight());
					exclusion = new android.graphics.Rect(0, extended_top, parent.getWidth(), parent.getHeight());
					parent.setSystemGestureExclusionRects(Collections.singletonList(exclusion));
				}
			});

		// Stick the document view and the buttons overlay into a parent view
		RelativeLayout layout = new RelativeLayout(this);
		layout.setBackgroundColor(Color.rgb(8, 9, 10));
		layout.addView(mDocView);
		layout.addView(mButtonsView);
		setContentView(layout);
		rememberInH2XLibrary();
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		if((requestCode==H2X_PICK_ADD_IMAGE_REQUEST||requestCode==H2X_PICK_REPLACE_IMAGE_REQUEST)&&resultCode==RESULT_OK&&data!=null&&data.getData()!=null){
			byte[] bytes=h2xReadUriBytes(data.getData());
			if(bytes==null||bytes.length==0){Toast.makeText(this,"Không đọc được ảnh",Toast.LENGTH_LONG).show();super.onActivityResult(requestCode,resultCode,data);return;}
			if(requestCode==H2X_PICK_REPLACE_IMAGE_REQUEST&&mSelectedEditImage!=null&&mSelectedEditImagePage>=0){if(core.h2xReplaceImageBlock(mSelectedEditImagePage,mSelectedEditImage,bytes)){mDocView.h2xRefreshPreserveViewport();Toast.makeText(this,"Đã thay ảnh",Toast.LENGTH_SHORT).show();}else Toast.makeText(this,"Không thể thay ảnh này",Toast.LENGTH_LONG).show();}
			else{Toast.makeText(this,"Thêm ảnh mới nằm ngoài Chỉnh sửa đối tượng PDF.",Toast.LENGTH_SHORT).show();}
			super.onActivityResult(requestCode,resultCode,data);return;
		}
		if(requestCode==H2X_SIGNATURE_IMAGE_REQUEST){
			if(resultCode==RESULT_OK&&data!=null&&data.getData()!=null){byte[] bytes=h2xReadUriBytes(data.getData());int pg=h2xCurrentPage();PointF sz=core.getPageSize(pg);if(bytes!=null&&core.h2xAddImageStamp(pg,new PointF(Math.max(20,sz.x*.35f),Math.max(20,sz.y*.72f)),bytes)){mDocView.h2xRefreshPreserveViewport();h2xShortWarning("Đã thêm chữ ký");}else h2xShortWarning("Không thể thêm ảnh chữ ký");}
			super.onActivityResult(requestCode,resultCode,data);return;
		}
		if(requestCode==H2X_MERGE_PDF_REQUEST){
			if(resultCode==RESULT_OK&&data!=null&&data.getData()!=null){byte[] bytes=h2xReadUriBytes(data.getData());if(bytes!=null&&core.h2xMergePdfBytes(bytes)){h2xReloadAfterPageTreeChange(Math.max(0,core.countPages()-1));h2xShortWarning("Đã gộp PDF");}else h2xShortWarning("Không thể gộp PDF này");}
			super.onActivityResult(requestCode,resultCode,data);return;
		}
		if(requestCode==H2X_EXPORT_PAGES_REQUEST){
			if(resultCode==RESULT_OK&&data!=null&&data.getData()!=null&&mPendingExportFrom>=0){h2xExportPendingPages(data.getData());}
			mPendingExportFrom=mPendingExportTo=-1;super.onActivityResult(requestCode,resultCode,data);return;
		}
		if(requestCode==H2X_SAVE_AS_REQUEST){if(resultCode==RESULT_OK&&data!=null&&data.getData()!=null)saveAnnotatedCopy(data.getData());super.onActivityResult(requestCode,resultCode,data);return;}
		switch (requestCode) {
		case OUTLINE_REQUEST:
			if (resultCode >= RESULT_FIRST_USER && mDocView != null) {
				mDocView.pushHistory();
				mDocView.setDisplayedViewIndex(resultCode-RESULT_FIRST_USER);
			}
			break;
		}
		super.onActivityResult(requestCode, resultCode, data);
	}

	@Override
	protected void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);

		if (mDocKey != null && mDocView != null) {
			if (mDocTitle != null)
				outState.putString("DocTitle", mDocTitle);

			// Store current page in the prefs against the file name,
			// so that we can pick it up each time the file is loaded
			// Other info is needed only for screen-orientation change,
			// so it can go in the bundle
			SharedPreferences prefs = getPreferences(Context.MODE_PRIVATE);
			SharedPreferences.Editor edit = prefs.edit();
			edit.putInt("page"+mDocKey, mDocView.getDisplayedViewIndex());
			edit.apply();
		}

		if (!mButtonsVisible)
			outState.putBoolean("ButtonsHidden", true);

		if (mTopBarMode == TopBarMode.Search)
			outState.putBoolean("SearchMode", true);
	}

	@Override
	protected void onPause() {
		super.onPause();

		if (mSearchTask != null)
			mSearchTask.stop();

		if (mDocKey != null && mDocView != null) {
			SharedPreferences prefs = getPreferences(Context.MODE_PRIVATE);
			SharedPreferences.Editor edit = prefs.edit();
			edit.putInt("page"+mDocKey, mDocView.getDisplayedViewIndex());
			edit.apply();
		}
	}

	public void onDestroy()
	{
		if(mH2XToolHintPopup!=null){try{mH2XToolHintPopup.dismiss();}catch(Exception ignored){}mH2XToolHintPopup=null;}
		if(mH2XTransientToast!=null){mH2XTransientToast.cancel();mH2XTransientToast=null;}
		if (mDocView != null) {
			mDocView.applyToChildren(new ReaderView.ViewMapper() {
				@Override
				public void applyToView(View view) {
					((PageView)view).releaseBitmaps();
				}
			});
		}
		if (core != null)
			core.onDestroy();
		core = null;
		if (mH2XOcrEngine != null) { try { mH2XOcrEngine.close(); } catch (Throwable ignored) {} mH2XOcrEngine = null; }
		super.onDestroy();
	}

	private void setButtonEnabled(ImageButton button, boolean enabled) {
		button.setEnabled(enabled);
		button.clearColorFilter();
		button.setAlpha(enabled ? 1f : 0.45f);
	}

	private void setLinkHighlight(boolean highlight) {
		mLinkHighlight = highlight;
		// LINK_COLOR tint
		mLinkButton.clearColorFilter();
		mLinkButton.setAlpha(highlight ? 1f : 0.92f);
		// Inform pages of the change.
		mDocView.setLinksEnabled(highlight);
	}

	private void updateBookmarkTint(int page) {
		if (mBookmarkButton == null || mDocKey == null) return;
		boolean saved = getPreferences(Context.MODE_PRIVATE).getBoolean("bookmark:" + mDocKey + ":" + page, false);
		mBookmarkButton.clearColorFilter();
		mBookmarkButton.setAlpha(saved ? 1f : 0.78f);
	}

	private void toggleBookmark() {
		if (mDocView == null || mDocKey == null) return;
		int page = mDocView.getDisplayedViewIndex();
		SharedPreferences prefs = getPreferences(Context.MODE_PRIVATE);
		String key = "bookmark:" + mDocKey + ":" + page;
		boolean next = !prefs.getBoolean(key, false);
		prefs.edit().putBoolean(key, next).apply();
		updateBookmarkTint(page);
		Toast.makeText(this, next ? "Đã đánh dấu trang" : "Đã bỏ đánh dấu", Toast.LENGTH_SHORT).show();
	}


	private void h2xAfterAnnotation(boolean ok){
		if(!ok){ Log.w(APP,"Annotation was not committed"); return; }
		mAnnotationSessionEdits++;
		if(mDocView!=null)mDocView.h2xRefreshCurrentPageInPlace();
	}
	private void h2xRestoreDocumentTitle(){
		if(mDocNameView==null)return;
		String title=core==null?null:core.getTitle();
		if(title!=null&&!title.trim().isEmpty())mDocNameView.setText(title);
		else if(mDocTitle!=null)mDocNameView.setText(mDocTitle);
	}

	private void h2xShowToolStatus(String status){
		// v2.0.2: the top row is reserved for the document title. Tool names are
		// shown as short-lived hints anchored to the tool icon instead.
		h2xRestoreDocumentTitle();
	}

	private void h2xShortWarning(String message){
		if(message==null||message.trim().isEmpty())return;
		if(mH2XTransientToast!=null)mH2XTransientToast.cancel();
		mH2XTransientToast=Toast.makeText(this,message,Toast.LENGTH_SHORT);
		mH2XTransientToast.show();
	}

	private void h2xShowToolHint(View anchor,String label){
		if(anchor==null||label==null||label.trim().isEmpty())return;
		if(mH2XToolHintPopup!=null){try{mH2XToolHintPopup.dismiss();}catch(Exception ignored){}}
		TextView hint=new TextView(this);
		hint.setText(label);
		hint.setTextColor(Color.WHITE);
		hint.setTextSize(12f);
		hint.setGravity(android.view.Gravity.CENTER);
		hint.setPadding(dp(12),dp(6),dp(12),dp(6));
		android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
		bg.setColor(Color.rgb(29,29,31));
		bg.setCornerRadius(dp(8));
		bg.setStroke(dp(1),Color.rgb(255,106,0));
		hint.setBackground(bg);
		PopupWindow popup=new PopupWindow(hint,android.view.ViewGroup.LayoutParams.WRAP_CONTENT,android.view.ViewGroup.LayoutParams.WRAP_CONTENT,false);
		popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
		popup.setOutsideTouchable(false);
		popup.setClippingEnabled(true);
		mH2XToolHintPopup=popup;
		try{popup.showAsDropDown(anchor,0,dp(3));}catch(Exception ignored){return;}
		anchor.postDelayed(()->{if(mH2XToolHintPopup==popup){try{popup.dismiss();}catch(Exception ignored){}mH2XToolHintPopup=null;}},1500);
	}

	private String h2xAnnotationStatus(ReaderView.H2XAnnotationMode mode){
		if(mode==ReaderView.H2XAnnotationMode.INK)return "Bút chì";
		if(mode==ReaderView.H2XAnnotationMode.HIGHLIGHT)return "Highlight";
		if(mode==ReaderView.H2XAnnotationMode.UNDERLINE)return "Gạch chân";
		if(mode==ReaderView.H2XAnnotationMode.STRIKEOUT)return "Gạch ngang";
		if(mode==ReaderView.H2XAnnotationMode.NOTE)return "Text Note";
		if(mode==ReaderView.H2XAnnotationMode.CALLOUT)return "Note mũi tên";
		return null;
	}

	private String h2xEditStatus(ReaderView.H2XEditMode mode){
		if(mode==ReaderView.H2XEditMode.TEXT)return "Chỉnh Text";
		if(mode==ReaderView.H2XEditMode.IMAGE)return "Chỉnh Image";
		return null;
	}

	private void setAnnotationMode(ReaderView.H2XAnnotationMode mode){
		if(mode!=ReaderView.H2XAnnotationMode.NOTE)h2xClearNoteSelection();
		mH2XAnnotationMode=mode;
		if(mDocView!=null){
			mDocView.h2xSetAnnotationMode(mode);
			if(mode==ReaderView.H2XAnnotationMode.HIGHLIGHT)mDocView.h2xSetLiveMarkupStyle(colorInt(mHighlightColor),mHighlightOpacity);
		}
		h2xUpdateAnnotationToolSelection(mode);
		showToolOptions(mode);
		h2xRestoreDocumentTitle();
	}

	private void h2xUpdateAnnotationToolSelection(ReaderView.H2XAnnotationMode mode){
		if(mButtonsView==null)return;
		int[] ids={R.id.annotDraw,R.id.annotHighlight,R.id.annotUnderline,R.id.annotStrike,R.id.annotNote,R.id.annotCallout};
		ReaderView.H2XAnnotationMode[] modes={ReaderView.H2XAnnotationMode.INK,ReaderView.H2XAnnotationMode.HIGHLIGHT,ReaderView.H2XAnnotationMode.UNDERLINE,ReaderView.H2XAnnotationMode.STRIKEOUT,ReaderView.H2XAnnotationMode.NOTE,ReaderView.H2XAnnotationMode.CALLOUT};
		for(int i=0;i<ids.length;i++){
			View tool=mButtonsView.findViewById(ids[i]);
			if(tool!=null){
				boolean active=mode==modes[i];
				tool.setSelected(active);
				tool.setAlpha(active?1f:0.86f);
			}
		}
	}

	private void bindAnnotationToolbar(){
		mButtonsView.findViewById(R.id.annotDraw).setOnClickListener(v->{setAnnotationMode(ReaderView.H2XAnnotationMode.INK);h2xShowToolHint(v,"Bút chì");});
		mButtonsView.findViewById(R.id.annotHighlight).setOnClickListener(v->{setAnnotationMode(ReaderView.H2XAnnotationMode.HIGHLIGHT);h2xShowToolHint(v,"Highlight");});
		mButtonsView.findViewById(R.id.annotUnderline).setOnClickListener(v->{setAnnotationMode(ReaderView.H2XAnnotationMode.UNDERLINE);h2xShowToolHint(v,"Gạch chân");});
		mButtonsView.findViewById(R.id.annotStrike).setOnClickListener(v->{setAnnotationMode(ReaderView.H2XAnnotationMode.STRIKEOUT);h2xShowToolHint(v,"Gạch ngang");});
		mButtonsView.findViewById(R.id.annotNote).setOnClickListener(v->{setAnnotationMode(ReaderView.H2XAnnotationMode.NOTE);h2xShowToolHint(v,"Text Note");});
		mButtonsView.findViewById(R.id.annotCallout).setOnClickListener(v->{setAnnotationMode(ReaderView.H2XAnnotationMode.CALLOUT);h2xShowToolHint(v,"Note mũi tên");});
	}

	private void enterAnnotationToolbar(){
		if(mH2XEditMode!=ReaderView.H2XEditMode.NONE){
			h2xShortWarning("Thoát khỏi phần Chỉnh sửa để sang Chú thích.");
			return;
		}
		if(core==null || !core.h2xCanAnnotate()){
			Toast.makeText(this,"PDF này không cho phép chú thích",Toast.LENGTH_LONG).show();
			return;
		}
		mAnnotationSessionEdits=0;
		if(mAnnotationBar!=null)mAnnotationBar.setVisibility(View.VISIBLE);
		if(mDocView!=null){mDocView.h2xSetLiveInkColor(colorInt(mPenColor));mDocView.h2xSetLiveInkWidth(mPenWidth*2f);}
		setAnnotationMode(ReaderView.H2XAnnotationMode.INK);
	}

	private void closeAnnotationToolbar(){
		setAnnotationMode(ReaderView.H2XAnnotationMode.NONE);
		if(mAnnotationBar!=null)mAnnotationBar.setVisibility(View.GONE);
		if(mToolOptionBar!=null)mToolOptionBar.setVisibility(View.GONE);
	}

	private void confirmLeaveAnnotationMode(){
		if(mAnnotationSessionEdits<=0){
			closeAnnotationToolbar();
			return;
		}
		new AlertDialog.Builder(this)
			.setTitle("Thoát chế độ chú thích")
			.setMessage("Bạn muốn giữ các thay đổi vừa thực hiện?")
			.setPositiveButton("Giữ thay đổi",(d,w)->{
				mAnnotationSessionEdits=0;
				closeAnnotationToolbar();
			})
			.setNegativeButton("Không giữ",(d,w)->{
				for(int i=0;i<mAnnotationSessionEdits;i++){
					if(!core.h2xUndo())break;
				}
				mAnnotationSessionEdits=0;
				mDocView.h2xRefreshPreserveViewport();
				closeAnnotationToolbar();
			})
			.setNeutralButton("Hủy",null)
			.show();
	}

	private boolean writeAnnotatedPdf(Uri destination){
		if(destination==null)return false;
		File tmp=new File(getCacheDir(),"h2x_save_"+System.currentTimeMillis()+".pdf");
		try{
			if(!core.h2xSaveToFile(tmp.getAbsolutePath()))return false;
			InputStream in=new FileInputStream(tmp);
			OutputStream out=getContentResolver().openOutputStream(destination,"w");
			if(out==null){in.close();return false;}
			byte[] b=new byte[131072];int n;
			while((n=in.read(b))>0)out.write(b,0,n);
			out.flush();out.close();in.close();
			return true;
		}catch(Exception e){
			Log.e(APP,"Lưu PDF thất bại",e);
			return false;
		}finally{
			tmp.delete();
		}
	}

	private void finishToLibrary(){
		closeAnnotationToolbar();
		closeEditToolbar();
		super.onBackPressed();
		if(mReturnToLibraryActivity){
			Intent intent=getPackageManager().getLaunchIntentForPackage(getComponentName().getPackageName());
			if(intent!=null)startActivity(intent);
		}
	}

	private void saveCurrentAndExit(){
		if(mSourceUri!=null && writeAnnotatedPdf(mSourceUri)){
			Toast.makeText(this,"Đã lưu tài liệu",Toast.LENGTH_SHORT).show();
			finishToLibrary();
		}else{
			mExitAfterSave=true;
			Toast.makeText(this,"Không thể ghi đè file gốc. Hãy chọn nơi lưu bản mới.",Toast.LENGTH_LONG).show();
			startSaveAs();
		}
	}

	private void requestDocumentExit(){
		if(mH2XEditMode!=ReaderView.H2XEditMode.NONE){closeEditToolbar();return;}
		if(mPresentationMode){
			exitPresentationMode();
			showButtons();
			return;
		}
		if(mH2XAnnotationMode!=ReaderView.H2XAnnotationMode.NONE){
			closeAnnotationToolbar();
			return;
		}
		if(core!=null && core.h2xHasUnsavedChanges()){
			new AlertDialog.Builder(this)
				.setTitle("Thoát tài liệu")
				.setMessage("Tài liệu có thay đổi chưa được lưu.")
				.setPositiveButton("Lưu",(d,w)->saveCurrentAndExit())
				.setNeutralButton("Lưu thành...",(d,w)->{
					mExitAfterSave=true;
					startSaveAs();
				})
				.setNegativeButton("Không lưu",(d,w)->finishToLibrary())
				.show();
		}else{
			finishToLibrary();
		}
	}


	private String noteFontLabel(){if("Times-Roman".equals(mNoteFontName))return "Serif";if("Courier".equals(mNoteFontName))return "Mono";return "Sans";}
	private int colorInt(float[] c){return Color.rgb((int)(c[0]*255f),(int)(c[1]*255f),(int)(c[2]*255f));}
	private String colorName(float[] c){if(c[0]>.9f&&c[1]>.7f&&c[2]<.25f)return "Vàng";if(c[0]>.9f&&c[1]<.3f&&c[2]<.3f)return "Đỏ";if(c[0]>.9f&&c[1]>.3f&&c[1]<.6f&&c[2]<.2f)return "Cam H2X";if(c[2]>.8f&&c[0]<.4f)return "Xanh dương";if(c[1]>.6f&&c[0]<.4f)return "Xanh lá";if(c[0]>.5f&&c[2]>.5f)return "Tím";if(c[0]<.15f&&c[1]<.15f&&c[2]<.15f)return "Đen";if(c[0]>.9f&&c[1]>.9f&&c[2]>.9f)return "Trắng";return "Màu";}
	private void showToolOptions(ReaderView.H2XAnnotationMode mode){if(mToolOptionBar==null)return;boolean a=mode!=ReaderView.H2XAnnotationMode.NONE;mToolOptionBar.setVisibility(a?View.VISIBLE:View.GONE);if(!a)return;mPenOptions.setVisibility(mode==ReaderView.H2XAnnotationMode.INK?View.VISIBLE:View.GONE);mHighlightOptions.setVisibility(mode==ReaderView.H2XAnnotationMode.HIGHLIGHT?View.VISIBLE:View.GONE);mUnderlineOptions.setVisibility(mode==ReaderView.H2XAnnotationMode.UNDERLINE?View.VISIBLE:View.GONE);mStrikeOptions.setVisibility(mode==ReaderView.H2XAnnotationMode.STRIKEOUT?View.VISIBLE:View.GONE);mTextOptions.setVisibility((mode==ReaderView.H2XAnnotationMode.NOTE||mode==ReaderView.H2XAnnotationMode.CALLOUT)?View.VISIBLE:View.GONE);}
	private void refreshToolOptionLabels(){
		setToolTint(R.id.penColor,colorInt(mPenColor));
		setToolTint(R.id.highlightColor,colorInt(mHighlightColor));
		setToolTint(R.id.underlineColor,colorInt(mUnderlineColor));
		setToolTint(R.id.strikeColor,colorInt(mStrikeColor));
		setToolTint(R.id.noteTextColor,colorInt(mNoteTextColor));
		setToolTint(R.id.noteBackgroundColor,mNoteBackgroundColor==null?Color.WHITE:colorInt(mNoteBackgroundColor));
		setToolTint(R.id.noteBold,mNoteBold?Color.rgb(255,106,0):Color.WHITE);
		setToolTint(R.id.noteItalic,mNoteItalic?Color.rgb(255,106,0):Color.WHITE);
	}
	private void setToolTint(int id,int color){View v=mButtonsView.findViewById(id);if(v instanceof ImageButton)((ImageButton)v).setColorFilter(color);else if(v instanceof android.widget.ImageView)((android.widget.ImageView)v).setColorFilter(color);}


	private interface H2XColorConsumer{void accept(float[] c);}
	private void showColorPalette(String title,H2XColorConsumer consumer){
		final String[] names={"Cam H2X","Đỏ","Vàng","Xanh lá","Xanh dương","Tím","Đen","Trắng"};
		final int[] sw={Color.rgb(255,106,0),Color.rgb(255,46,46),Color.rgb(255,209,31),Color.rgb(38,184,107),Color.rgb(46,122,255),Color.rgb(158,71,224),Color.rgb(20,20,20),Color.WHITE};
		final float[][] cs={{1f,.42f,0f},{1f,.18f,.18f},{1f,.82f,.12f},{.15f,.72f,.42f},{.18f,.48f,1f},{.62f,.28f,.88f},{.05f,.05f,.05f},{1f,1f,1f}};
		android.widget.ScrollView scroll=new android.widget.ScrollView(this);
		scroll.setFillViewport(true);
		LinearLayout list=new LinearLayout(this);
		list.setOrientation(LinearLayout.VERTICAL);
		list.setPadding(dp(18),dp(8),dp(18),dp(8));
		scroll.addView(list,new android.widget.ScrollView.LayoutParams(android.widget.ScrollView.LayoutParams.MATCH_PARENT,android.widget.ScrollView.LayoutParams.WRAP_CONTENT));
		AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setView(scroll).setNegativeButton("Hủy",null).create();
		for(int n=0;n<names.length;n++){
			final int idx=n;
			LinearLayout row=new LinearLayout(this);
			row.setOrientation(LinearLayout.HORIZONTAL);
			row.setGravity(android.view.Gravity.CENTER_VERTICAL);
			row.setPadding(dp(8),0,dp(8),0);
			View chip=new View(this);
			LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(dp(24),dp(24));
			cp.setMargins(0,0,dp(14),0);
			chip.setLayoutParams(cp);
			android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
			bg.setCornerRadius(dp(5)); bg.setColor(sw[n]); bg.setStroke(dp(1),Color.rgb(110,110,110)); chip.setBackground(bg);
			TextView label=new TextView(this);
			label.setText(names[n]); label.setTextSize(16); label.setTextColor(Color.WHITE);
			label.setGravity(android.view.Gravity.CENTER_VERTICAL); label.setSingleLine(true);
			row.addView(chip); row.addView(label,new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.MATCH_PARENT,1f));
			row.setOnClickListener(v->{consumer.accept(cs[idx]);refreshToolOptionLabels();dialog.dismiss();});
			list.addView(row,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(52)));
		}
		dialog.setOnShowListener(x->{
			android.view.Window w=dialog.getWindow();
			if(w!=null){
				int width=(int)(getResources().getDisplayMetrics().widthPixels*.86f);
				int maxHeight=(int)(getResources().getDisplayMetrics().heightPixels*.72f);
				w.setLayout(width,Math.min(dp(520),maxHeight));
			}
		});
		dialog.show();
	}

	private void showBackgroundPalette(String title,H2XColorConsumer consumer){
		final String[] names={"Trong suốt","Cam H2X","Đỏ","Vàng","Xanh lá","Xanh dương","Tím","Đen","Trắng"};
		final int[] sw={Color.TRANSPARENT,Color.rgb(255,106,0),Color.rgb(255,46,46),Color.rgb(255,209,31),Color.rgb(38,184,107),Color.rgb(46,122,255),Color.rgb(158,71,224),Color.rgb(20,20,20),Color.WHITE};
		final float[][] cs={null,{1f,.42f,0f},{1f,.18f,.18f},{1f,.82f,.12f},{.15f,.72f,.42f},{.18f,.48f,1f},{.62f,.28f,.88f},{.05f,.05f,.05f},{1f,1f,1f}};
		LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);list.setPadding(dp(18),dp(8),dp(18),dp(8));
		AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setView(list).setNegativeButton("Hủy",null).create();
		for(int n=0;n<names.length;n++){final int idx=n;LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(android.view.Gravity.CENTER_VERTICAL);row.setPadding(dp(8),0,dp(8),0);
			TextView chip=new TextView(this);chip.setText(idx==0?"▧":"");chip.setTextColor(Color.WHITE);chip.setGravity(android.view.Gravity.CENTER);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(dp(26),dp(26));cp.setMargins(0,0,dp(14),0);chip.setLayoutParams(cp);
			android.graphics.drawable.GradientDrawable cBg=new android.graphics.drawable.GradientDrawable();cBg.setCornerRadius(dp(5));cBg.setColor(idx==0?Color.rgb(70,70,70):sw[n]);cBg.setStroke(dp(1),Color.rgb(130,130,130));chip.setBackground(cBg);
			TextView label=new TextView(this);label.setText(names[n]);label.setTextSize(16);label.setTextColor(Color.WHITE);row.addView(chip);row.addView(label,new LinearLayout.LayoutParams(0,dp(52),1f));
			row.setOnClickListener(v->{consumer.accept(cs[idx]);refreshToolOptionLabels();dialog.dismiss();});list.addView(row,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(52)));}
		dialog.show();
	}
	private void showAlignmentPicker(boolean applyToSelected){
		String[] labels={"Dóng trái","Dóng giữa","Dóng phải"};
		final AlertDialog[] h=new AlertDialog[1];h[0]=new AlertDialog.Builder(this).setTitle("Dóng hàng").setSingleChoiceItems(labels,mNoteAlignment,(d,k)->{mNoteAlignment=k;refreshToolOptionLabels();h[0].dismiss();if(applyToSelected){applySelectedNoteStyle(null);showNotePropertyPopup();}}).setNegativeButton("Hủy",null).create();h[0].show();
	}

	private void selectTextColor(int selected,int... ids){for(int id:ids){TextView t=(TextView)mButtonsView.findViewById(id);if(t!=null)t.setTextColor(id==selected?Color.rgb(255,106,0):Color.WHITE);}}
	private void showChoiceDialog(String title, String[] labels, int selected, android.content.DialogInterface.OnClickListener listener){
		new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(labels, selected, listener).setNegativeButton("Hủy",null).show();
	}
	private void bindToolOptions(){
		mButtonsView.findViewById(R.id.penColor).setOnClickListener(v->showColorPalette("Màu bút",c->{mPenColor=c;mH2XAnnotationColor=c;if(mDocView!=null)mDocView.h2xSetLiveInkColor(colorInt(c));refreshToolOptionLabels();}));
		mButtonsView.findViewById(R.id.penWidth).setOnClickListener(v->{
			String[] a={"1 - Mảnh","2 - Vừa","4 - Đậm","6 - Rất đậm"}; float[] w={1f,2f,4f,6f};
			int sel=mPenWidth<=1?0:mPenWidth<=2?1:mPenWidth<=4?2:3;
			final AlertDialog[] holder=new AlertDialog[1];
			holder[0]=new AlertDialog.Builder(this).setTitle("Độ dày bút").setSingleChoiceItems(a,sel,(d,k)->{mPenWidth=w[k];if(mDocView!=null)mDocView.h2xSetLiveInkWidth(mPenWidth*2f);holder[0].dismiss();}).setNegativeButton("Hủy",null).create(); holder[0].show();
		});
		mButtonsView.findViewById(R.id.highlightColor).setOnClickListener(v->showColorPalette("Màu tô sáng",c->{mHighlightColor=c;if(mDocView!=null)mDocView.h2xSetLiveMarkupStyle(colorInt(c),mHighlightOpacity);refreshToolOptionLabels();}));
		mButtonsView.findViewById(R.id.highlightOpacity).setOnClickListener(v->{
			String[] a={"25% - Nhẹ","45% - Vừa","65% - Đậm"}; float[] vals={.25f,.45f,.65f}; int sel=mHighlightOpacity<.35f?0:mHighlightOpacity<.55f?1:2;
			final AlertDialog[] h=new AlertDialog[1]; h[0]=new AlertDialog.Builder(this).setTitle("Độ đậm highlight").setSingleChoiceItems(a,sel,(d,k)->{mHighlightOpacity=vals[k];if(mDocView!=null)mDocView.h2xSetLiveMarkupStyle(colorInt(mHighlightColor),mHighlightOpacity);h[0].dismiss();}).setNegativeButton("Hủy",null).create(); h[0].show();
		});
		mButtonsView.findViewById(R.id.underlineColor).setOnClickListener(v->showColorPalette("Màu gạch dưới",c->{mUnderlineColor=c;refreshToolOptionLabels();}));
		mButtonsView.findViewById(R.id.underlineWidth).setOnClickListener(v->{
			String[] a={"Mảnh","Vừa","Đậm"}; float[] vals={.8f,1.5f,2.5f}; int sel=mUnderlineWidth<1?0:mUnderlineWidth<2?1:2;
			final AlertDialog[] h=new AlertDialog[1]; h[0]=new AlertDialog.Builder(this).setTitle("Độ dày gạch dưới").setSingleChoiceItems(a,sel,(d,k)->{mUnderlineWidth=vals[k];h[0].dismiss();}).setNegativeButton("Hủy",null).create(); h[0].show();
		});
		mButtonsView.findViewById(R.id.strikeColor).setOnClickListener(v->showColorPalette("Màu gạch ngang",c->{mStrikeColor=c;refreshToolOptionLabels();}));
		mButtonsView.findViewById(R.id.strikeWidth).setOnClickListener(v->{
			String[] a={"Mảnh","Vừa","Đậm"}; float[] vals={.8f,1.5f,2.5f}; int sel=mStrikeWidth<1?0:mStrikeWidth<2?1:2;
			final AlertDialog[] h=new AlertDialog[1]; h[0]=new AlertDialog.Builder(this).setTitle("Độ dày gạch ngang").setSingleChoiceItems(a,sel,(d,k)->{mStrikeWidth=vals[k];h[0].dismiss();}).setNegativeButton("Hủy",null).create(); h[0].show();
		});
		mButtonsView.findViewById(R.id.noteFont).setOnClickListener(v->{
			String[] labels={"Sans","Serif","Mono"}; String[] fonts={"Helvetica","Times-Roman","Courier"}; int sel="Times-Roman".equals(mNoteFontName)?1:"Courier".equals(mNoteFontName)?2:0;
			final AlertDialog[] h=new AlertDialog[1]; h[0]=new AlertDialog.Builder(this).setTitle("Chọn font").setSingleChoiceItems(labels,sel,(d,k)->{mNoteFontName=fonts[k];refreshToolOptionLabels();h[0].dismiss();}).setNegativeButton("Hủy",null).create(); h[0].show();
		});
		mButtonsView.findViewById(R.id.noteSize).setOnClickListener(v->{
			String[] labels={"8 pt","10 pt","12 pt","14 pt","16 pt","18 pt","20 pt","24 pt","28 pt","32 pt"}; float[] sizes={8,10,12,14,16,18,20,24,28,32};
			int sel=3; for(int k=0;k<sizes.length;k++)if(Math.abs(mNoteFontSize-sizes[k])<.1f)sel=k;
			final AlertDialog[] h=new AlertDialog[1]; h[0]=new AlertDialog.Builder(this).setTitle("Cỡ chữ").setSingleChoiceItems(labels,sel,(d,k)->{mNoteFontSize=sizes[k];refreshToolOptionLabels();h[0].dismiss();}).setNegativeButton("Hủy",null).create(); h[0].show();
		});
		mButtonsView.findViewById(R.id.noteBold).setOnClickListener(v->{mNoteBold=!mNoteBold;refreshToolOptionLabels();});
		mButtonsView.findViewById(R.id.noteItalic).setOnClickListener(v->{mNoteItalic=!mNoteItalic;refreshToolOptionLabels();});
		mButtonsView.findViewById(R.id.noteTextColor).setOnClickListener(v->showColorPalette("Màu chữ",c->{mNoteTextColor=c;refreshToolOptionLabels();}));
		mButtonsView.findViewById(R.id.noteBackgroundColor).setOnClickListener(v->showBackgroundPalette("Màu nền",c->{mNoteBackgroundColor=c;refreshToolOptionLabels();}));
		mButtonsView.findViewById(R.id.noteAlign).setOnClickListener(v->showAlignmentPicker(false));
		refreshToolOptionLabels();
	}
	private void setEditMode(ReaderView.H2XEditMode mode){
		mH2XEditMode=mode==null?ReaderView.H2XEditMode.NONE:mode;
		if(mDocView!=null)mDocView.h2xSetEditMode(mH2XEditMode);
		h2xUpdateEditToolSelection();h2xRestoreDocumentTitle();
	}
	private void h2xUpdateEditToolSelection(){
		if(mButtonsView==null)return;int[] ids={R.id.editTextTool,R.id.editImageTool,R.id.editLinkTool};
		ReaderView.H2XEditMode[] modes={ReaderView.H2XEditMode.TEXT,ReaderView.H2XEditMode.IMAGE,ReaderView.H2XEditMode.LINK};
		for(int i=0;i<ids.length;i++){View v=mButtonsView.findViewById(ids[i]);if(v!=null){boolean a=mH2XEditMode==modes[i];v.setSelected(a);v.setAlpha(a?1f:.78f);}}
	}
	private int h2xCurrentPage(){return mDocView==null?0:Math.max(0,Math.min(core.countPages()-1,mDocView.getDisplayedViewIndex()));}
	private void bindEditToolbar(){
		View v;
		v=mButtonsView.findViewById(R.id.editTextTool);if(v!=null)v.setOnClickListener(x->{setEditMode(ReaderView.H2XEditMode.TEXT);h2xShowToolHint(x,"Chỉnh Text");});
		v=mButtonsView.findViewById(R.id.editImageTool);if(v!=null)v.setOnClickListener(x->{setEditMode(ReaderView.H2XEditMode.IMAGE);h2xShowToolHint(x,"Chỉnh Image");});
		v=mButtonsView.findViewById(R.id.editLinkTool);if(v!=null)v.setOnClickListener(x->{setEditMode(ReaderView.H2XEditMode.LINK);h2xShowToolHint(x,"Link");});
		v=mButtonsView.findViewById(R.id.editCropTool);if(v!=null)v.setOnClickListener(x->{setEditMode(ReaderView.H2XEditMode.NONE);h2xShowToolHint(x,"Crop trang");showCropDialog(h2xCurrentPage());});
		v=mButtonsView.findViewById(R.id.editRotateTool);if(v!=null)v.setOnClickListener(x->{setEditMode(ReaderView.H2XEditMode.NONE);h2xShowToolHint(x,"Xoay trang");int p=h2xCurrentPage();if(core.h2xRotatePage(p,90)){mDocView.h2xRefreshPreserveViewport();}});
		v=mButtonsView.findViewById(R.id.editFormTool);if(v!=null)v.setOnClickListener(x->{setEditMode(ReaderView.H2XEditMode.NONE);h2xShowToolHint(x,"Biểu mẫu");showFormManager();});
		v=mButtonsView.findViewById(R.id.editOcrTool);if(v!=null)v.setOnClickListener(x->{setEditMode(ReaderView.H2XEditMode.NONE);h2xShowToolHint(x,"Nhận dạng Text");showTextRecognitionMenu(x);});
		v=mButtonsView.findViewById(R.id.editAdvancedTool);if(v!=null)v.setOnClickListener(x->{setEditMode(ReaderView.H2XEditMode.NONE);h2xShowToolHint(x,"Công cụ Edit");showAdvancedEditMenu(x);});
	}

	private void enterEditToolbar(){
		if(mH2XAnnotationMode!=ReaderView.H2XAnnotationMode.NONE){h2xShortWarning("Thoát khỏi phần Chú thích để sang Chỉnh sửa.");return;}
		if(core==null||!core.h2xCanAnnotate()){h2xShortWarning("PDF này không cho phép chỉnh sửa");return;}
		if(mEditBar!=null)mEditBar.setVisibility(View.VISIBLE);setEditMode(ReaderView.H2XEditMode.TEXT);
	}
	private void closeEditToolbar(){
		mH2XEditMode=ReaderView.H2XEditMode.NONE;if(mDocView!=null)mDocView.h2xSetEditMode(ReaderView.H2XEditMode.NONE);if(mEditBar!=null)mEditBar.setVisibility(View.GONE);mPendingEditImageBytes=null;mSelectedEditImage=null;mSelectedEditImagePage=-1;if(mDocView!=null)mDocView.h2xClearSelectedEditObject();h2xUpdateEditToolSelection();h2xRestoreDocumentTitle();
	}
	private void h2xPickImage(boolean replace){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("image/*");startActivityForResult(i,replace?H2X_PICK_REPLACE_IMAGE_REQUEST:H2X_PICK_ADD_IMAGE_REQUEST);}
	private byte[] h2xReadUriBytes(Uri uri){try{InputStream in=getContentResolver().openInputStream(uri);if(in==null)return null;ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[65536];int n;while((n=in.read(b))>0){out.write(b,0,n);if(out.size()>64*1024*1024)break;}in.close();return out.toByteArray();}catch(Exception e){Log.e(APP,"Read URI failed",e);return null;}}
	private void h2xHandleEditTap(int page,ReaderView.H2XEditMode mode,PointF point){
		if(core==null||point==null)return;
		if(mode==ReaderView.H2XEditMode.TEXT){MuPDFCore.H2XTextBlockInfo hit=core.h2xFindTextBlockAt(page,point);if(hit==null){h2xShortWarning("Không tìm thấy Text tại vị trí này");return;}showCoreTextObjectMenu(page,point,hit);return;}
		if(mode==ReaderView.H2XEditMode.IMAGE){MuPDFCore.H2XImageStampInfo stamp=core.h2xFindImageStampAt(page,point);if(stamp!=null){mDocView.h2xSetSelectedEditObject(page,stamp.index,stamp.rect);showCoreStampMenu(page,stamp);return;}mDocView.h2xClearSelectedEditObject();MuPDFCore.H2XImageBlockInfo hit=core.h2xFindImageBlockAt(page,point);if(hit==null){h2xShortWarning("Không tìm thấy Image tại vị trí này");return;}mSelectedEditImage=hit;mSelectedEditImagePage=page;showCoreImageMenu();return;}
		if(mode==ReaderView.H2XEditMode.LINK){showLinkAt(page,point);return;}
	}
	private void showCoreTextObjectMenu(final int page,final PointF point,final MuPDFCore.H2XTextBlockInfo hit){
		String[] items={"Sửa nội dung","Xóa Text","Tạo Link cho Text"};new AlertDialog.Builder(this).setTitle("Text trong PDF").setItems(items,(d,w)->{if(w==0)showCoreEditTextDialog(page,point,hit);else if(w==1){if(core.h2xDeleteTextBlock(page,hit))mDocView.h2xRefreshPreserveViewport();}else showCreateLinkDialog(page,hit.rect);}).setNegativeButton("Đóng",null).show();
	}
	private void showLinkAt(final int page,final PointF point){
		MuPDFCore.H2XLinkInfo existing=core.h2xFindLinkAt(page,point);if(existing!=null){String[] items={"Sửa Link","Xóa Link"};new AlertDialog.Builder(this).setTitle(existing.uri==null?"Link":"Link: "+existing.uri).setItems(items,(d,w)->{if(w==0)showEditExistingLinkDialog(page,existing);else if(core.h2xDeleteLink(page,existing.index))mDocView.h2xRefreshPreserveViewport();}).setNegativeButton("Đóng",null).show();return;}
		MuPDFCore.H2XTextBlockInfo tb=core.h2xFindTextBlockAt(page,point);if(tb!=null){showCreateLinkDialog(page,tb.rect);return;}MuPDFCore.H2XImageBlockInfo ib=core.h2xFindImageBlockAt(page,point);if(ib!=null){showCreateLinkDialog(page,ib.rect);return;}h2xShortWarning("Chạm vào Text hoặc Image để tạo Link");
	}
	private void showCoreEditTextDialog(final int page,final PointF point,final MuPDFCore.H2XTextBlockInfo existing){
		final LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(18),dp(10),dp(18),0);box.setBackgroundColor(Color.rgb(40,40,42));
		final EditText input=new EditText(this);input.setText(existing==null?"":existing.text);input.setTextColor(Color.WHITE);input.setHintTextColor(Color.GRAY);input.setHint(existing==null?"Nhập text mới":"Chỉnh nội dung text");input.setTextSize(existing==null?14f:Math.max(8f,existing.fontSize));input.setMinLines(3);box.addView(input,new LinearLayout.LayoutParams(-1,dp(130)));
		final LinearLayout fmt=new LinearLayout(this);fmt.setGravity(android.view.Gravity.CENTER);final ImageButton bold=notePopupIcon(R.drawable.ic_bold_h2x,Color.WHITE),italic=notePopupIcon(R.drawable.ic_italic_h2x,Color.WHITE);fmt.addView(bold,new LinearLayout.LayoutParams(dp(50),dp(46)));fmt.addView(italic,new LinearLayout.LayoutParams(dp(50),dp(46)));box.addView(fmt);
		final boolean[] bi={false,false};View.OnClickListener apply=v->{if(v==bold)bi[0]=!bi[0];else bi[1]=!bi[1];input.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF,(bi[0]?android.graphics.Typeface.BOLD:0)|(bi[1]?android.graphics.Typeface.ITALIC:0)));bold.setColorFilter(bi[0]?Color.rgb(255,106,0):Color.WHITE);italic.setColorFilter(bi[1]?Color.rgb(255,106,0):Color.WHITE);};bold.setOnClickListener(apply);italic.setOnClickListener(apply);
		new AlertDialog.Builder(this).setTitle(existing==null?"Thêm Text":"Chỉnh sửa Text").setView(box).setNegativeButton("Hủy",null).setPositiveButton("Lưu",(d,w)->{String t=input.getText().toString();if(t.trim().isEmpty())return;String font=bi[0]?(bi[1]?"Helvetica-BoldOblique":"Helvetica-Bold"):(bi[1]?"Helvetica-Oblique":"Helvetica");boolean ok=existing==null?core.h2xAddEditText(page,point,t,font,input.getTextSize()/getResources().getDisplayMetrics().scaledDensity,new float[]{.07f,.07f,.07f}):core.h2xReplaceTextBlock(page,existing,t,font,input.getTextSize()/getResources().getDisplayMetrics().scaledDensity,new float[]{.07f,.07f,.07f});if(ok)mDocView.h2xRefreshPreserveViewport();else Toast.makeText(this,"Không thể chỉnh text này",Toast.LENGTH_LONG).show();}).show();
	}
	private void showCoreStampMenu(final int page,final MuPDFCore.H2XImageStampInfo stamp){final String[] items={"Di chuyển / Resize","Xóa ảnh"};new AlertDialog.Builder(this).setTitle("Ảnh H2X").setItems(items,(d,which)->{if(which==0){mDocView.h2xSetSelectedEditObject(page,stamp.index,stamp.rect);Toast.makeText(this,"Giữ và kéo để di chuyển; kéo handle góc để resize",Toast.LENGTH_LONG).show();}else if(core.h2xDeleteImageStamp(page,stamp.index)){mDocView.h2xClearSelectedEditObject();mDocView.h2xRefreshPreserveViewport();}}).setNegativeButton("Đóng",null).show();}
	private void showCoreImageMenu(){
		if(mSelectedEditImage==null)return;final String[] items={"Thay ảnh","Xóa ảnh"};new AlertDialog.Builder(this).setTitle("Chỉnh sửa ảnh").setItems(items,(d,which)->{if(which==0)h2xPickImage(true);else if(core.h2xDeleteImageBlock(mSelectedEditImagePage,mSelectedEditImage)){mSelectedEditImage=null;mSelectedEditImagePage=-1;mDocView.h2xRefreshPreserveViewport();}}).setNegativeButton("Đóng",null).show();
	}


	private EditText h2xField(String hint,String value,boolean numeric){EditText e=new EditText(this);e.setHint(hint);e.setHintTextColor(Color.GRAY);e.setTextColor(Color.WHITE);e.setSingleLine(true);if(value!=null)e.setText(value);if(numeric)e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);return e;}
	private int h2xInt(EditText e,int def){try{return Integer.parseInt(e.getText().toString().trim());}catch(Exception ex){return def;}}
	private float h2xFloat(EditText e,float def){try{return Float.parseFloat(e.getText().toString().trim());}catch(Exception ex){return def;}}
	private LinearLayout h2xDialogColumn(){LinearLayout b=new LinearLayout(this);b.setOrientation(LinearLayout.VERTICAL);b.setPadding(dp(18),dp(8),dp(18),dp(4));b.setBackgroundColor(Color.rgb(35,35,37));return b;}

	private void showCreateLinkDialog(final int page,final com.artifex.mupdf.fitz.Rect rect){
		String[] types={"Website / URL","Trang trong PDF"};new AlertDialog.Builder(this).setTitle("Tạo Link").setItems(types,(d,w)->{if(w==0){final EditText in=h2xField("https://...","https://",false);new AlertDialog.Builder(this).setTitle("Link website").setView(in).setNegativeButton("Hủy",null).setPositiveButton("Tạo",(dd,ww)->{String u=in.getText().toString().trim();if(core.h2xAddUriLink(page,rect,u)){mDocView.h2xRefreshPreserveViewport();h2xShortWarning("Đã tạo Link");}else h2xShortWarning("Không thể tạo Link");}).show();}else{final EditText in=h2xField("Số trang","1",true);new AlertDialog.Builder(this).setTitle("Link tới trang").setView(in).setNegativeButton("Hủy",null).setPositiveButton("Tạo",(dd,ww)->{int target=h2xInt(in,1)-1;if(core.h2xAddPageLink(page,rect,target)){mDocView.h2xRefreshPreserveViewport();h2xShortWarning("Đã tạo Link tới trang "+(target+1));}else h2xShortWarning("Số trang không hợp lệ");}).show();}}).setNegativeButton("Hủy",null).show();
	}
	private void showEditExistingLinkDialog(final int page,final MuPDFCore.H2XLinkInfo info){final EditText in=h2xField("URI",info.uri,false);new AlertDialog.Builder(this).setTitle("Sửa Link").setView(in).setNegativeButton("Hủy",null).setPositiveButton("Lưu",(d,w)->{if(core.h2xUpdateLink(page,info.index,in.getText().toString())){mDocView.h2xRefreshPreserveViewport();h2xShortWarning("Đã sửa Link");}else h2xShortWarning("Không thể sửa Link");}).show();}

	private void showCropDialog(final int page){
		LinearLayout box=h2xDialogColumn();TextView tip=new TextView(this);tip.setText("Nhập phần trăm cắt từ mỗi cạnh (0–45%).");tip.setTextColor(Color.LTGRAY);box.addView(tip);final EditText l=h2xField("Trái %","5",true),top=h2xField("Trên %","5",true),r=h2xField("Phải %","5",true),bot=h2xField("Dưới %","5",true);box.addView(l);box.addView(top);box.addView(r);box.addView(bot);
		new AlertDialog.Builder(this).setTitle("Crop trang "+(page+1)).setView(box).setNeutralButton("Reset",(d,w)->{if(core.h2xResetCropPage(page))mDocView.h2xRefreshPreserveViewport();}).setNegativeButton("Hủy",null).setPositiveButton("Crop",(d,w)->{float a=h2xFloat(l,0)/100f,b=h2xFloat(top,0)/100f,c=h2xFloat(r,0)/100f,e=h2xFloat(bot,0)/100f;if(core.h2xCropPage(page,a,b,c,e))mDocView.h2xRefreshPreserveViewport();else h2xShortWarning("Không thể Crop với kích thước này");}).show();
	}

	private void showAdvancedEditMenu(View anchor){
		PopupMenu menu=new PopupMenu(this,anchor);String[] items={"Watermark","Header","Footer","Page Number","Signature","Xóa Watermark/Header/Footer/Page Number","Quản lý trang"};for(String s:items)menu.getMenu().add(s);menu.setOnMenuItemClickListener(item->{String s=item.getTitle().toString();if("Watermark".equals(s))showWatermarkDialog();else if("Header".equals(s))showOverlayDialog("HEADER",0);else if("Footer".equals(s))showOverlayDialog("FOOTER",4);else if("Page Number".equals(s))showPageNumberDialog();else if("Signature".equals(s))showSignatureChoice();else if(s.startsWith("Xóa Watermark")){int n=core.h2xDeleteOverlays(null);mDocView.h2xRefreshPreserveViewport();h2xShortWarning("Đã xóa "+n+" đối tượng");}else showPageManager();return true;});menu.show();
	}
	private void showWatermarkDialog(){
		LinearLayout b=h2xDialogColumn();final EditText text=h2xField("Nội dung watermark","H2X",false),size=h2xField("Cỡ chữ","36",true),opacity=h2xField("Opacity %","18",true),from=h2xField("Từ trang","1",true),to=h2xField("Đến trang",String.valueOf(core.countPages()),true);b.addView(text);b.addView(size);b.addView(opacity);b.addView(from);b.addView(to);
		new AlertDialog.Builder(this).setTitle("Watermark").setView(b).setNegativeButton("Hủy",null).setPositiveButton("Áp dụng",(d,w)->{int f=h2xInt(from,1)-1,e=h2xInt(to,core.countPages())-1;float fs=h2xFloat(size,36),op=h2xFloat(opacity,18)/100f;if(core.h2xAddOverlayRange("WATERMARK",text.getText().toString(),f,e,6,fs,op,new float[]{.45f,.45f,.45f}))mDocView.h2xRefreshPreserveViewport();}).show();
	}
	private void showOverlayDialog(final String kind,final int defaultPos){
		LinearLayout b=h2xDialogColumn();final EditText text=h2xField("Nội dung",kind.equals("HEADER")?"H2X Reader":"",false),from=h2xField("Từ trang","1",true),to=h2xField("Đến trang",String.valueOf(core.countPages()),true);b.addView(text);b.addView(from);b.addView(to);final String[] positions=kind.equals("HEADER")?new String[]{"Trên trái","Trên giữa","Trên phải"}:new String[]{"Dưới trái","Dưới giữa","Dưới phải"};final int[] pos={defaultPos};
		new AlertDialog.Builder(this).setTitle(kind.equals("HEADER")?"Header":"Footer").setView(b).setSingleChoiceItems(positions,kind.equals("HEADER")?0:1,(d,w)->pos[0]=kind.equals("HEADER")?w:w+3).setNegativeButton("Hủy",null).setPositiveButton("Áp dụng",(d,w)->{if(core.h2xAddOverlayRange(kind,text.getText().toString(),h2xInt(from,1)-1,h2xInt(to,core.countPages())-1,pos[0],10f,.9f,new float[]{.25f,.25f,.25f}))mDocView.h2xRefreshPreserveViewport();}).show();
	}
	private void showPageNumberDialog(){
		LinearLayout b=h2xDialogColumn();final EditText prefix=h2xField("Prefix","",false),suffix=h2xField("Suffix","",false),from=h2xField("Từ trang","1",true),to=h2xField("Đến trang",String.valueOf(core.countPages()),true);b.addView(prefix);b.addView(suffix);b.addView(from);b.addView(to);final String[] posLabels={"Dưới trái","Dưới giữa","Dưới phải","Trên trái","Trên giữa","Trên phải"};final int[] pos={4};
		new AlertDialog.Builder(this).setTitle("Page Number").setView(b).setSingleChoiceItems(posLabels,1,(d,w)->pos[0]=w<3?w+3:w-3).setNegativeButton("Hủy",null).setPositiveButton("Áp dụng",(d,w)->{String tpl=prefix.getText().toString()+"{n}"+suffix.getText().toString();if(core.h2xAddOverlayRange("PAGE_NO",tpl,h2xInt(from,1)-1,h2xInt(to,core.countPages())-1,pos[0],10f,.95f,new float[]{.2f,.2f,.2f}))mDocView.h2xRefreshPreserveViewport();}).show();
	}


	private String h2xFormTypeLabel(int type){
		if(type==PDFWidget.TYPE_TEXT)return "Text";if(type==PDFWidget.TYPE_CHECKBOX)return "Checkbox";if(type==PDFWidget.TYPE_RADIOBUTTON)return "Radio";
		if(type==PDFWidget.TYPE_COMBOBOX)return "Combo";if(type==PDFWidget.TYPE_LISTBOX)return "List";if(type==PDFWidget.TYPE_SIGNATURE)return "Signature";if(type==PDFWidget.TYPE_BUTTON)return "Button";return "Field";
	}
	private String h2xSignatureStatus(MuPDFCore.H2XFormField f){
		if(!f.signed)return "Chưa ký";switch(f.signatureStatus){case PDFWidget.SIGNATURE_ERROR_OKAY:return "Chữ ký hợp lệ";case PDFWidget.SIGNATURE_ERROR_NO_CERTIFICATE:return "Không có certificate";case PDFWidget.SIGNATURE_ERROR_DIGEST_FAILURE:return "Digest không hợp lệ";case PDFWidget.SIGNATURE_ERROR_SELF_SIGNED:return "Certificate tự ký";case PDFWidget.SIGNATURE_ERROR_SELF_SIGNED_IN_CHAIN:return "Có certificate tự ký trong chain";case PDFWidget.SIGNATURE_ERROR_NOT_TRUSTED:return "Certificate chưa được tin cậy";default:return "Đã ký (trạng thái "+f.signatureStatus+")";}
	}
	private TextView h2xFormLabel(String text){TextView v=new TextView(this);v.setText(text);v.setTextColor(Color.LTGRAY);v.setTextSize(11);v.setPadding(dp(4),dp(5),dp(4),dp(3));return v;}

	private void showTextRecognitionMenu(View anchor){
		PopupMenu pm=new PopupMenu(this,anchor);
		pm.getMenu().add("Đọc Text trang hiện tại");
		pm.getMenu().add("OCR trang hiện tại");
		pm.getMenu().add("OCR nhiều trang");
		pm.getMenu().add("Tìm trong OCR");
		pm.getMenu().add("Kiểm tra toàn bộ tài liệu");
		pm.setOnMenuItemClickListener(item->{String s=item.getTitle().toString();if(s.startsWith("Đọc")){h2xReadCurrentPageText();return true;}if(s.equals("OCR trang hiện tại")){h2xOcrCurrentPage();return true;}if(s.startsWith("OCR nhiều")){h2xShowOcrRangeDialog();return true;}if(s.startsWith("Tìm trong")){h2xShowOcrSearchDialog();return true;}if(s.startsWith("Kiểm tra")){h2xScanDocumentForText();return true;}return false;});
		pm.show();
	}
	private String h2xOcrKey(int page){return (mDocKey==null?"document":mDocKey)+":"+page;}
	private void h2xSaveOcrText(int page,String value){getSharedPreferences(H2X_OCR_PREFS,MODE_PRIVATE).edit().putString(h2xOcrKey(page),value==null?"":value).apply();}
	private String h2xLoadOcrText(int page){return getSharedPreferences(H2X_OCR_PREFS,MODE_PRIVATE).getString(h2xOcrKey(page),"");}
	private H2XOcrEngine h2xOcrEngine(){if(mH2XOcrEngine==null)mH2XOcrEngine=new H2XOcrEngine();return mH2XOcrEngine;}

	private void h2xReadCurrentPageText(){
		final int page=h2xCurrentPage(); MuPDFCore.H2XTextRecognitionInfo info=core.h2xExtractPageText(page);
		String value=(info!=null&&info.hasNativeText)?info.text:h2xLoadOcrText(page);
		if(value==null||value.trim().isEmpty()){new AlertDialog.Builder(this).setTitle("Nhận dạng Text").setMessage("Trang "+(page+1)+" không có lớp text. Chạy OCR trên thiết bị?").setPositiveButton("OCR",(d,w)->h2xOcrCurrentPage()).setNegativeButton("Đóng",null).show();return;}
		h2xShowRecognizedText(page,value,(info!=null&&info.hasNativeText)?"Text PDF":"OCR H2X");
	}
	private void h2xShowRecognizedText(final int page,String value,String source){
		final EditText text=new EditText(this);text.setText(value);text.setTextColor(Color.WHITE);text.setSelectAllOnFocus(false);text.setPadding(dp(16),dp(12),dp(16),dp(12));text.setMinLines(8);text.setMaxLines(18);text.setHorizontallyScrolling(false);
		new AlertDialog.Builder(this).setTitle(source+" – Trang "+(page+1)).setView(text).setPositiveButton("Copy",(d,w)->{ClipboardManager cm=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);if(cm!=null)cm.setPrimaryClip(ClipData.newPlainText("H2X OCR",text.getText().toString()));h2xShortWarning("Đã copy text");}).setNeutralButton("Tìm từ này",(d,w)->h2xShowOcrSearchDialog()).setNegativeButton("Đóng",null).show();
	}
	private void h2xOcrCurrentPage(){h2xOcrSinglePage(h2xCurrentPage(),true,null);}
	private void h2xOcrSinglePage(final int page,final boolean showResult,final Runnable done){
		final AlertDialog progress=showResult?new AlertDialog.Builder(this).setTitle("OCR Việt + Anh").setMessage("Đang render trang "+(page+1)+"...").setCancelable(false).create():null;if(progress!=null)progress.show();
		new Thread(()->{final Bitmap bm=core.h2xRenderPageForOcr(page,2200);runOnUiThread(()->{if(bm==null){if(progress!=null)progress.dismiss();h2xShortWarning("Không render được trang để OCR");if(done!=null)done.run();return;}if(progress!=null)progress.setMessage("Đang nhận dạng trang "+(page+1)+"...");h2xOcrEngine().recognize(bm,new H2XOcrEngine.Callback(){public void onSuccess(H2XOcrEngine.Result result){try{bm.recycle();}catch(Throwable ignored){}if(progress!=null)try{progress.dismiss();}catch(Throwable ignored){}h2xSaveOcrText(page,result.text);if(showResult){if(result.hasText())h2xShowRecognizedText(page,result.text,"OCR H2X");else h2xShortWarning("Không nhận dạng được text trên trang này");}if(done!=null)done.run();}public void onError(Throwable error){try{bm.recycle();}catch(Throwable ignored){}if(progress!=null)try{progress.dismiss();}catch(Throwable ignored){}Log.e(APP,"OCR failed",error);h2xShortWarning("OCR lỗi: "+(error==null?"unknown":error.getMessage()));if(done!=null)done.run();}});});}).start();
	}
	private void h2xShowOcrRangeDialog(){
		LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(18),dp(8),dp(18),0);final EditText from=new EditText(this),to=new EditText(this);from.setHint("Từ trang");to.setHint("Đến trang");from.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);to.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);from.setText(String.valueOf(h2xCurrentPage()+1));to.setText(String.valueOf(Math.min(core.countPages(),h2xCurrentPage()+5)));box.addView(from);box.addView(to);
		new AlertDialog.Builder(this).setTitle("OCR nhiều trang – Việt + Anh").setView(box).setNegativeButton("Hủy",null).setPositiveButton("OCR",(d,w)->{int a=Math.max(0,h2xInt(from,1)-1),b=Math.min(core.countPages()-1,h2xInt(to,core.countPages())-1);if(a>b){h2xShortWarning("Page range không hợp lệ");return;}h2xRunOcrRange(a,b);}).show();
	}
	private void h2xRunOcrRange(final int from,final int to){
		final AlertDialog progress=new AlertDialog.Builder(this).setTitle("OCR Việt + Anh").setMessage("Chuẩn bị...").setCancelable(false).create();progress.show();final int[] ok={0};h2xOcrRangeStep(from,to,ok,progress);
	}
	private void h2xOcrRangeStep(final int page,final int to,final int[] ok,final AlertDialog progress){
		if(page>to){try{progress.dismiss();}catch(Throwable ignored){}h2xShortWarning("OCR xong "+ok[0]+" trang có text");return;}
		progress.setMessage("Trang "+(page+1)+" / "+(to+1)+"...");
		new Thread(()->{final Bitmap bm=core.h2xRenderPageForOcr(page,2000);runOnUiThread(()->{if(bm==null){h2xOcrRangeStep(page+1,to,ok,progress);return;}h2xOcrEngine().recognize(bm,new H2XOcrEngine.Callback(){public void onSuccess(H2XOcrEngine.Result result){try{bm.recycle();}catch(Throwable ignored){}h2xSaveOcrText(page,result.text);if(result.hasText())ok[0]++;h2xOcrRangeStep(page+1,to,ok,progress);}public void onError(Throwable error){try{bm.recycle();}catch(Throwable ignored){}Log.e(APP,"OCR range failed page "+page,error);h2xOcrRangeStep(page+1,to,ok,progress);}});});}).start();
	}
	private void h2xShowOcrSearchDialog(){final EditText q=new EditText(this);q.setHint("Nhập từ cần tìm trong OCR");q.setSingleLine(true);new AlertDialog.Builder(this).setTitle("Tìm trong OCR").setView(q).setNegativeButton("Hủy",null).setPositiveButton("Tìm",(d,w)->h2xFindInOcr(q.getText().toString())).show();}
	private void h2xFindInOcr(String query){String q=query==null?"":query.trim().toLowerCase(Locale.ROOT);if(q.isEmpty())return;int start=Math.max(0,h2xCurrentPage());for(int n=0;n<core.countPages();n++){int p=(start+n)%core.countPages();String text=h2xLoadOcrText(p);if(text!=null&&text.toLowerCase(Locale.ROOT).contains(q)){mDocView.setDisplayedViewIndex(p);h2xShortWarning("OCR: tìm thấy ở trang "+(p+1));return;}}h2xShortWarning("Không tìm thấy trong OCR đã lưu");}
	private void h2xScanDocumentForText(){
		final int pages=core.h2xPageCount();if(pages<=0)return;final AlertDialog progress=new AlertDialog.Builder(this).setTitle("Kiểm tra Text").setMessage("Đang kiểm tra 1 / "+pages+"...").setCancelable(false).create();progress.show();
		new Thread(()->{final ArrayList<Integer> scans=new ArrayList<>();int nativePages=0,ocrPages=0;for(int i=0;i<pages;i++){MuPDFCore.H2XTextRecognitionInfo info=core.h2xExtractPageText(i);if(info!=null&&info.hasNativeText)nativePages++;else if(!h2xLoadOcrText(i).trim().isEmpty())ocrPages++;else scans.add(i);final int n=i+1;runOnUiThread(()->{if(progress.isShowing())progress.setMessage("Đang kiểm tra "+n+" / "+pages+"...");});}final int nativeCount=nativePages,ocrCount=ocrPages;runOnUiThread(()->{try{progress.dismiss();}catch(Throwable ignored){}String msg="Text PDF: "+nativeCount+" trang\nOCR H2X: "+ocrCount+" trang\nChưa có text: "+scans.size()+" trang";new AlertDialog.Builder(DocumentActivity.this).setTitle("Kết quả nhận dạng").setMessage(msg).setPositiveButton(scans.isEmpty()?"OK":"OCR các trang thiếu",(d,w)->{if(!scans.isEmpty())h2xRunOcrMissing(scans,0);}).setNegativeButton(scans.isEmpty()?null:"Đóng",null).show();});}).start();
	}
	private void h2xRunOcrMissing(final ArrayList<Integer> pages,final int index){if(index>=pages.size()){h2xShortWarning("Đã OCR các trang thiếu text");return;}h2xOcrSinglePage(pages.get(index),false,()->h2xRunOcrMissing(pages,index+1));}

	private void showFormManager(){
		final ArrayList<MuPDFCore.H2XFormField> fields=core.h2xListFormFields(250);if(fields.isEmpty()){h2xShortWarning("PDF này không có biểu mẫu");return;}
		android.widget.ScrollView sv=new android.widget.ScrollView(this);LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);list.setPadding(dp(12),dp(8),dp(12),dp(12));sv.addView(list);
		TextView head=h2xFormLabel("Tìm thấy "+fields.size()+" trường biểu mẫu. Chạm vào trường để sửa. Thay đổi được lưu trong Undo/Redo.");head.setTextSize(12);head.setTextColor(Color.WHITE);list.addView(head);
		for(MuPDFCore.H2XFormField f:fields){
			LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(10),dp(7),dp(10),dp(8));android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();bg.setColor(Color.rgb(28,29,31));bg.setCornerRadius(dp(10));bg.setStroke(dp(1),Color.rgb(65,66,70));card.setBackground(bg);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.setMargins(0,dp(5),0,dp(5));list.addView(card,cp);
			TextView title=h2xFormLabel("Trang "+(f.page+1)+"  •  "+f.displayName()+"  •  "+h2xFormTypeLabel(f.type)+(f.readOnly?"  •  Chỉ đọc":""));title.setTextColor(Color.WHITE);title.setTextSize(12);card.addView(title);
			if(f.type==PDFWidget.TYPE_TEXT){EditText e=new EditText(this);e.setText(f.value==null?"":f.value);e.setTextColor(Color.WHITE);e.setHintTextColor(Color.GRAY);e.setSingleLine(!f.multiline);if(f.password)e.setTransformationMethod(PasswordTransformationMethod.getInstance());e.setEnabled(!f.readOnly);card.addView(e,new LinearLayout.LayoutParams(-1,f.multiline?dp(76):dp(46)));if(!f.readOnly){TextView save=h2xFormLabel("✓  Lưu trường");save.setTextColor(Color.rgb(255,106,0));save.setTextSize(12);save.setGravity(android.view.Gravity.RIGHT);save.setPadding(dp(8),dp(7),dp(8),dp(7));card.addView(save);save.setOnClickListener(v->{if(core.h2xSetFormText(f.page,f.index,e.getText().toString())){mDocView.h2xRefreshPreserveViewport();h2xShortWarning("Đã cập nhật "+f.displayName());}else h2xShortWarning("Không thể cập nhật field");});}}
			else if(f.type==PDFWidget.TYPE_CHECKBOX||f.type==PDFWidget.TYPE_RADIOBUTTON){TextView b=h2xFormLabel((f.value==null||f.value.isEmpty()?"○":"●")+"  "+(f.value==null?"":f.value));b.setTextSize(15);b.setTextColor(f.readOnly?Color.GRAY:Color.rgb(255,106,0));b.setPadding(dp(8),dp(9),dp(8),dp(9));card.addView(b);if(!f.readOnly)b.setOnClickListener(v->{if(core.h2xToggleFormButton(f.page,f.index)){mDocView.h2xRefreshPreserveViewport();h2xShortWarning("Đã cập nhật "+f.displayName());}else h2xShortWarning("Không thể thay đổi field");});}
			else if(f.type==PDFWidget.TYPE_COMBOBOX||f.type==PDFWidget.TYPE_LISTBOX){TextView b=h2xFormLabel("▾  "+(f.value==null?"Chọn giá trị":f.value));b.setTextSize(14);b.setTextColor(f.readOnly?Color.GRAY:Color.WHITE);b.setPadding(dp(8),dp(9),dp(8),dp(9));card.addView(b);if(!f.readOnly)b.setOnClickListener(v->{String[] opts=f.options;if(opts==null||opts.length==0){h2xShortWarning("Field này không có danh sách lựa chọn");return;}new AlertDialog.Builder(this).setTitle(f.displayName()).setItems(opts,(d,which)->{if(core.h2xSetFormChoice(f.page,f.index,opts[which])){mDocView.h2xRefreshPreserveViewport();h2xShortWarning("Đã chọn "+opts[which]);}}).setNegativeButton("Hủy",null).show();});}
			else if(f.type==PDFWidget.TYPE_SIGNATURE){TextView s=h2xFormLabel(h2xSignatureStatus(f));s.setTextSize(13);s.setTextColor(f.signed?Color.rgb(70,200,120):Color.rgb(255,170,70));card.addView(s);}
			else{TextView val=h2xFormLabel(f.value==null?"":f.value);card.addView(val);}
		}
		new AlertDialog.Builder(this).setTitle("Biểu mẫu PDF").setView(sv).setNegativeButton("Đóng",null).setPositiveButton("Lưu",(d,w)->{saveCurrentWithoutExit();}).show();
	}
	private static class H2XSignaturePad extends View{
		private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);private final Path path=new Path();private boolean empty=true;
		H2XSignaturePad(Context c){super(c);paint.setColor(Color.BLACK);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(5f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);setBackgroundColor(Color.WHITE);}
		@Override protected void onDraw(Canvas c){super.onDraw(c);c.drawPath(path,paint);}
		@Override public boolean onTouchEvent(android.view.MotionEvent e){float x=e.getX(),y=e.getY();if(e.getAction()==android.view.MotionEvent.ACTION_DOWN){path.moveTo(x,y);empty=false;invalidate();return true;}if(e.getAction()==android.view.MotionEvent.ACTION_MOVE||e.getAction()==android.view.MotionEvent.ACTION_UP){path.lineTo(x,y);invalidate();return true;}return true;}
		void clear(){path.reset();empty=true;invalidate();}boolean isEmpty(){return empty;}
		byte[] png(){Bitmap bm=Bitmap.createBitmap(Math.max(1,getWidth()),Math.max(1,getHeight()),Bitmap.Config.ARGB_8888);Canvas c=new Canvas(bm);c.drawColor(Color.TRANSPARENT);c.drawPath(path,paint);ByteArrayOutputStream out=new ByteArrayOutputStream();bm.compress(Bitmap.CompressFormat.PNG,100,out);bm.recycle();return out.toByteArray();}
	}
	private void showSignatureChoice(){String[] a={"Vẽ chữ ký","Import ảnh chữ ký"};new AlertDialog.Builder(this).setTitle("Signature").setItems(a,(d,w)->{if(w==0)showSignatureDialog();else{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("image/*");startActivityForResult(i,H2X_SIGNATURE_IMAGE_REQUEST);}}).setNegativeButton("Hủy",null).show();}
	private void showSignatureDialog(){
		LinearLayout box=h2xDialogColumn();final H2XSignaturePad pad=new H2XSignaturePad(this);box.addView(pad,new LinearLayout.LayoutParams(-1,dp(180)));TextView hint=new TextView(this);hint.setText("Ký bằng tay. Sau khi thêm, chọn Chỉnh Image để di chuyển/resize.");hint.setTextColor(Color.LTGRAY);hint.setPadding(0,dp(6),0,0);box.addView(hint);
		final AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Signature").setView(box).setNeutralButton("Xóa nét",null).setNegativeButton("Hủy",null).setPositiveButton("Thêm vào trang",null).create();dlg.setOnShowListener(x->{dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->pad.clear());dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{if(pad.isEmpty()){h2xShortWarning("Hãy ký trước");return;}int pg=h2xCurrentPage();PointF sz=core.getPageSize(pg);PointF at=new PointF(Math.max(20,sz.x*.35f),Math.max(20,sz.y*.72f));if(core.h2xAddImageStamp(pg,at,pad.png())){mDocView.h2xRefreshPreserveViewport();h2xShortWarning("Đã thêm chữ ký");dlg.dismiss();}else h2xShortWarning("Không thể thêm chữ ký");});});dlg.show();
	}

	private void showPageManager(){
		int p=h2xCurrentPage();String[] items={"Thumbnails","Xoay 90°","Crop trang","Nhân bản trang","Di chuyển trang...","Chèn trang trắng sau trang này","Xóa trang","Trích xuất / Chia tách...","Gộp PDF vào cuối"};
		new AlertDialog.Builder(this).setTitle("Trang "+(p+1)+" / "+core.countPages()).setItems(items,(d,w)->{if(w==0){showThumbnailNavigator();return;}H2XAuthUi.requireAdvanced(this,()->showPageManagerAction(p,w));}).setNegativeButton("Đóng",null).show();
	}
	private void showPageManagerAction(final int p,final int w){
		{if(w==1){if(core.h2xRotatePage(p,90))mDocView.h2xRefreshPreserveViewport();}else if(w==2)showCropDialog(p);else if(w==3){if(core.h2xDuplicatePage(p))h2xReloadAfterPageTreeChange(p+1);}else if(w==4)showMovePageDialog(p);else if(w==5){if(core.h2xInsertBlankPage(p))h2xReloadAfterPageTreeChange(p+1);}else if(w==6)confirmDeletePage(p);else if(w==7)showExportRangeDialog();else startMergePdfPicker();}
	}
	private void showMovePageDialog(final int page){final EditText e=h2xField("Chuyển tới vị trí trang",String.valueOf(page+1),true);new AlertDialog.Builder(this).setTitle("Di chuyển trang "+(page+1)).setView(e).setNegativeButton("Hủy",null).setPositiveButton("Di chuyển",(d,w)->{int to=h2xInt(e,page+1)-1;if(to<0||to>=core.countPages()){h2xShortWarning("Vị trí trang không hợp lệ");return;}if(core.h2xMovePage(page,to))h2xReloadAfterPageTreeChange(to);}).show();}
	private void confirmDeletePage(final int page){new AlertDialog.Builder(this).setTitle("Xóa trang "+(page+1)+"?").setMessage("Thao tác có thể Undo trước khi lưu.").setNegativeButton("Hủy",null).setPositiveButton("Xóa",(d,w)->{if(core.h2xDeletePage(page))h2xReloadAfterPageTreeChange(Math.min(page,core.countPages()-1));else h2xShortWarning("Không thể xóa trang cuối cùng");}).show();}
	private void showExportRangeDialog(){LinearLayout b=h2xDialogColumn();final EditText from=h2xField("Từ trang",String.valueOf(h2xCurrentPage()+1),true),to=h2xField("Đến trang",String.valueOf(h2xCurrentPage()+1),true);b.addView(from);b.addView(to);new AlertDialog.Builder(this).setTitle("Trích xuất / Chia tách PDF").setView(b).setNegativeButton("Hủy",null).setPositiveButton("Xuất PDF",(d,w)->{int f=h2xInt(from,1)-1,e=h2xInt(to,1)-1;if(f<0||e<f||e>=core.countPages()){h2xShortWarning("Khoảng trang không hợp lệ");return;}mPendingExportFrom=f;mPendingExportTo=e;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/pdf");i.putExtra(Intent.EXTRA_TITLE,"H2X_pages_"+(f+1)+"-"+(e+1)+".pdf");startActivityForResult(i,H2X_EXPORT_PAGES_REQUEST);}).show();}
	private void startMergePdfPicker(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/pdf");startActivityForResult(i,H2X_MERGE_PDF_REQUEST);}
	private void h2xExportPendingPages(Uri dest){File tmp=new File(getCacheDir(),"h2x_pages_"+System.currentTimeMillis()+".pdf");try{if(!core.h2xSavePageRangeToFile(tmp.getAbsolutePath(),mPendingExportFrom,mPendingExportTo))throw new IOException("Export failed");InputStream in=new FileInputStream(tmp);OutputStream out=getContentResolver().openOutputStream(dest,"w");if(out==null)throw new IOException("Cannot open output");byte[] buf=new byte[131072];int n;while((n=in.read(buf))>0)out.write(buf,0,n);out.flush();out.close();in.close();h2xShortWarning("Đã xuất PDF");}catch(Exception e){Log.e(APP,"Export pages",e);h2xShortWarning("Không thể xuất PDF");}finally{tmp.delete();}}
	private void h2xReloadAfterPageTreeChange(int target){if(core==null||mDocView==null)return;int safe=Math.max(0,Math.min(core.countPages()-1,target));mDocView.setAdapter(new PageAdapter(this,core));if(mPageSlider!=null)mPageSlider.setMax(Math.max(0,(core.countPages()-1)*mPageSliderRes));mDocView.setDisplayedViewIndex(safe);mDocView.post(()->mDocView.h2xFitWidth());}

	private void bindTopEditorActions(){
		if(mTopUndo!=null)mTopUndo.setOnClickListener(v->{if(core!=null&&core.h2xUndo()){if(mAnnotationSessionEdits>0)mAnnotationSessionEdits--;mDocView.h2xRefreshPreserveViewport();}});
		if(mTopRedo!=null)mTopRedo.setOnClickListener(v->{if(core!=null&&core.h2xRedo()){mAnnotationSessionEdits++;mDocView.h2xRefreshPreserveViewport();}});
		if(mTopSave!=null)mTopSave.setOnClickListener(v->saveCurrentWithoutExit());
	}
	private void saveCurrentWithoutExit(){if(core==null||!core.h2xHasUnsavedChanges())return;if(mSourceUri!=null&&writeAnnotatedPdf(mSourceUri)){mAnnotationSessionEdits=0;return;}mExitAfterSave=false;startSaveAs();}

	private void showAnnotationMenu(View anchor){
		if(core==null || !core.h2xCanAnnotate()){Toast.makeText(this,"PDF này không cho phép chú thích",Toast.LENGTH_LONG).show();return;}
		PopupMenu menu=new PopupMenu(this,anchor);
		String[] items={"Vẽ tay","Highlight","Underline","Gạch ngang","Text Note","Ghi chú mũi tên","Undo","Redo","Xong / quay lại đọc","Lưu bản sao..."};
		for(String s:items)menu.getMenu().add(s);
		menu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener(){public boolean onMenuItemClick(MenuItem item){
			String t=item.getTitle().toString();
			if("Vẽ tay".equals(t)){setAnnotationMode(ReaderView.H2XAnnotationMode.INK);return true;}
			if("Highlight".equals(t)){setAnnotationMode(ReaderView.H2XAnnotationMode.HIGHLIGHT);return true;}
			if("Underline".equals(t)){setAnnotationMode(ReaderView.H2XAnnotationMode.UNDERLINE);return true;}
			if("Gạch ngang".equals(t)){setAnnotationMode(ReaderView.H2XAnnotationMode.STRIKEOUT);return true;}
			if("Text Note".equals(t)){setAnnotationMode(ReaderView.H2XAnnotationMode.NOTE);return true;}
			if("Ghi chú mũi tên".equals(t)){setAnnotationMode(ReaderView.H2XAnnotationMode.CALLOUT);return true;}
			
			if("Undo".equals(t)){if(core.h2xUndo())mDocView.h2xRefreshPreserveViewport();else Toast.makeText(DocumentActivity.this,"Không có thao tác Undo",Toast.LENGTH_SHORT).show();return true;}
			if("Redo".equals(t)){if(core.h2xRedo())mDocView.h2xRefreshPreserveViewport();else Toast.makeText(DocumentActivity.this,"Không có thao tác Redo",Toast.LENGTH_SHORT).show();return true;}
			if("Xong / quay lại đọc".equals(t)){setAnnotationMode(ReaderView.H2XAnnotationMode.NONE);return true;}
			if("Lưu bản sao...".equals(t)){startSaveAs();return true;}
			return false;
		}});
		menu.show();
	}

	private String effectiveNoteFont(){
		String b=mNoteFontName==null?"Helvetica":mNoteFontName;
		if("Helvetica".equals(b)){if(mNoteBold&&mNoteItalic)return "Helvetica-BoldOblique";if(mNoteBold)return "Helvetica-Bold";if(mNoteItalic)return "Helvetica-Oblique";}
		if("Times-Roman".equals(b)){if(mNoteBold&&mNoteItalic)return "Times-BoldItalic";if(mNoteBold)return "Times-Bold";if(mNoteItalic)return "Times-Italic";}
		if("Courier".equals(b)){if(mNoteBold&&mNoteItalic)return "Courier-BoldOblique";if(mNoteBold)return "Courier-Bold";if(mNoteItalic)return "Courier-Oblique";}
		return b;
	}
	private void h2xSelectNote(int page,MuPDFCore.H2XFreeTextInfo info){
		mSelectedNotePage=page;mSelectedNoteIndex=info==null?-1:info.index;mSelectedNoteInfo=info;
		if(info!=null){
			mNoteFontName=info.baseFont; mNoteFontSize=info.fontSize; mNoteBold=info.bold; mNoteItalic=info.italic;
			mNoteTextColor=info.textColor; mNoteBackgroundColor=info.backgroundColor; mNoteAlignment=info.alignment;
			refreshToolOptionLabels();
		}
		if(mDocView!=null){if(info==null)mDocView.h2xClearSelectedNote();else mDocView.h2xSetSelectedNote(page,info.index,info.rect,info.calloutTarget==null?null:new PointF(info.calloutTarget.x,info.calloutTarget.y));}
	}
	private void h2xClearNoteSelection(){
		h2xSelectNote(-1,null);
		if(mNotePropertyPopup!=null){mNotePropertyPopup.dismiss();mNotePropertyPopup=null;}
	}
	private void h2xHandleNoteTap(int page,PointF point){
		MuPDFCore.H2XFreeTextInfo hit=core==null?null:core.h2xFindFreeTextAt(page,point);
		if(hit==null){h2xClearNoteSelection();return;}
		h2xSelectNote(page,hit);showNotePropertyPopup();
	}
	private void h2xHandleNoteDoubleTap(int page,PointF point){
		MuPDFCore.H2XFreeTextInfo hit=core==null?null:core.h2xFindFreeTextAt(page,point);
		if(hit!=null){h2xSelectNote(page,hit);showNotePropertyPopup();return;}
		h2xClearNoteSelection();showNoteDialog(page,point);
	}
	private void h2xHandleNoteLongPress(int page,PointF point){
		MuPDFCore.H2XFreeTextInfo hit=core==null?null:core.h2xFindFreeTextAt(page,point);
		if(hit!=null){h2xSelectNote(page,hit);if(mNotePropertyPopup!=null)mNotePropertyPopup.dismiss();}
		else h2xClearNoteSelection();
	}
	private void h2xCommitNoteRect(int page,int annotIndex,com.artifex.mupdf.fitz.Rect rect){
		MuPDFCore.H2XFreeTextInfo now=core==null?null:core.h2xGetFreeText(page,annotIndex); if(now==null)return;
		if(core.h2xUpdateFreeText(page,annotIndex,now.contents,effectiveNoteFont(),mNoteFontSize,mNoteTextColor,mNoteBackgroundColor,mNoteAlignment,rect)){
			h2xAfterAnnotation(true);MuPDFCore.H2XFreeTextInfo updated=core.h2xGetFreeText(page,annotIndex);if(updated!=null)h2xSelectNote(page,updated);
		}
	}
	private TextView notePopupButton(String text){
		TextView v=new TextView(this);v.setText(text);v.setTextColor(Color.WHITE);v.setTextSize(12);v.setGravity(android.view.Gravity.CENTER);v.setPadding(dp(8),dp(6),dp(8),dp(6));return v;
	}
	private ImageButton notePopupIcon(int drawable,int tint){
		ImageButton v=new ImageButton(this);
		v.setImageResource(drawable);
		v.setBackgroundColor(Color.TRANSPARENT);
		v.setPadding(dp(6),dp(6),dp(6),dp(6));
		v.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
		v.setColorFilter(tint);
		v.setMinimumWidth(0);v.setMinimumHeight(0);
		return v;
	}
	private TextView noteColorButton(float[] color,boolean transparent){
		TextView v=notePopupButton(transparent?"▧":"●");v.setTextSize(19);v.setTextColor(transparent?Color.WHITE:colorInt(color));return v;
	}
	private void showNotePropertyPopup(){
		if(mSelectedNoteInfo==null||mDocView==null)return;
		if(mNotePropertyPopup!=null){try{mNotePropertyPopup.dismiss();}catch(Exception ignored){}mNotePropertyPopup=null;}

		// Compact two-row palette: roughly 40% transparent, so it does not cover the PDF.
		LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
		panel.setPadding(dp(5),dp(4),dp(5),dp(4));
		android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
		bg.setColor(Color.argb(153,24,24,26)); // 60% opacity = ~40% transparent
		bg.setStroke(dp(1),Color.argb(145,255,106,0));
		bg.setCornerRadius(dp(11));panel.setBackground(bg);

		LinearLayout row1=new LinearLayout(this);row1.setOrientation(LinearLayout.HORIZONTAL);row1.setGravity(android.view.Gravity.CENTER);
		LinearLayout row2=new LinearLayout(this);row2.setOrientation(LinearLayout.HORIZONTAL);row2.setGravity(android.view.Gravity.CENTER);
		ImageButton edit=notePopupIcon(R.drawable.ic_edit_note_h2x,Color.WHITE),font=notePopupIcon(R.drawable.ic_font_h2x,Color.WHITE),plus=notePopupIcon(R.drawable.ic_zoom_in_h2x,Color.WHITE),minus=notePopupIcon(R.drawable.ic_zoom_out_h2x,Color.WHITE);
		ImageButton textColor=notePopupIcon(R.drawable.ic_text_color_h2x,colorInt(mNoteTextColor)),background=notePopupIcon(R.drawable.ic_fill_h2x,mNoteBackgroundColor==null?Color.WHITE:colorInt(mNoteBackgroundColor));
		int cell=dp(34);
		row1.addView(edit,new LinearLayout.LayoutParams(0,cell,1f));row1.addView(font,new LinearLayout.LayoutParams(0,cell,1f));row1.addView(textColor,new LinearLayout.LayoutParams(0,cell,.78f));row1.addView(background,new LinearLayout.LayoutParams(0,cell,.78f));row1.addView(plus,new LinearLayout.LayoutParams(0,cell,.82f));row1.addView(minus,new LinearLayout.LayoutParams(0,cell,.82f));
		edit.setOnClickListener(v->editSelectedNoteText());font.setOnClickListener(v->showSelectedNoteFontPicker());
		textColor.setOnClickListener(v->showColorPalette("Màu chữ",c->{mNoteTextColor=c;applySelectedNoteStyle(null);showNotePropertyPopup();}));
		background.setOnClickListener(v->showBackgroundPalette("Màu nền",c->{mNoteBackgroundColor=c;applySelectedNoteStyle(null);showNotePropertyPopup();}));
		plus.setOnClickListener(v->{mNoteFontSize=Math.min(72f,mNoteFontSize+2f);applySelectedNoteStyle(null);showNotePropertyPopup();});
		minus.setOnClickListener(v->{mNoteFontSize=Math.max(6f,mNoteFontSize-2f);applySelectedNoteStyle(null);showNotePropertyPopup();});

		ImageButton bold=notePopupIcon(R.drawable.ic_bold_h2x,mNoteBold?Color.rgb(255,106,0):Color.WHITE),italic=notePopupIcon(R.drawable.ic_italic_h2x,mNoteItalic?Color.rgb(255,106,0):Color.WHITE),align=notePopupIcon(R.drawable.ic_align_h2x,Color.WHITE),erase=notePopupIcon(R.drawable.ic_eraser_h2x,Color.WHITE);
		row2.addView(bold,new LinearLayout.LayoutParams(0,cell,1f));row2.addView(italic,new LinearLayout.LayoutParams(0,cell,1f));row2.addView(align,new LinearLayout.LayoutParams(0,cell,1f));row2.addView(erase,new LinearLayout.LayoutParams(0,cell,1f));
		bold.setOnClickListener(v->{mNoteBold=!mNoteBold;applySelectedNoteStyle(null);showNotePropertyPopup();});
		italic.setOnClickListener(v->{mNoteItalic=!mNoteItalic;applySelectedNoteStyle(null);showNotePropertyPopup();});
		align.setOnClickListener(v->showAlignmentPicker(true));erase.setOnClickListener(v->deleteSelectedNote());
		panel.addView(row1,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,cell));
		panel.addView(row2,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,cell));

		final int popupWidth=Math.min(getResources().getDisplayMetrics().widthPixels-dp(24),dp(360));
		final int popupHeight=dp(76);
		PopupWindow popup=new PopupWindow(panel,popupWidth,popupHeight,true);
		popup.setOutsideTouchable(true);popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
		popup.setClippingEnabled(true);
		if(android.os.Build.VERSION.SDK_INT>=21)popup.setElevation(dp(6));
		mNotePropertyPopup=popup;

		// Prefer ABOVE the selected note. If there is not enough room, fall below it.
		android.graphics.RectF noteRect=mDocView.h2xGetSelectedNoteReaderRect();
		int[] loc=new int[2];mDocView.getLocationOnScreen(loc);
		int screenW=getResources().getDisplayMetrics().widthPixels,screenH=getResources().getDisplayMetrics().heightPixels;
		int gap=dp(10),margin=dp(8);
		int x=(screenW-popupWidth)/2,y=(screenH-popupHeight)/2;
		if(noteRect!=null){
			float cx=loc[0]+noteRect.centerX();
			x=Math.round(cx-popupWidth/2f);
			int above=Math.round(loc[1]+noteRect.top)-popupHeight-gap;
			int below=Math.round(loc[1]+noteRect.bottom)+gap;
			if(above>=margin)y=above;
			else if(below+popupHeight<=screenH-margin)y=below;
			else y=Math.max(margin,Math.min(screenH-popupHeight-margin,above));
		}
		x=Math.max(margin,Math.min(screenW-popupWidth-margin,x));
		y=Math.max(margin,Math.min(screenH-popupHeight-margin,y));
		try{popup.showAtLocation(mDocView,android.view.Gravity.TOP|android.view.Gravity.LEFT,x,y);}catch(Exception ignored){mNotePropertyPopup=null;}
	}


	private void showSelectedNoteFontPicker(){
		String[] labels={"Sans","Serif","Mono"};String[] fonts={"Helvetica","Times-Roman","Courier"};int sel="Times-Roman".equals(mNoteFontName)?1:"Courier".equals(mNoteFontName)?2:0;
		final AlertDialog[] h=new AlertDialog[1];h[0]=new AlertDialog.Builder(this).setTitle("Kiểu chữ").setSingleChoiceItems(labels,sel,(d,k)->{mNoteFontName=fonts[k];applySelectedNoteStyle(null);refreshToolOptionLabels();h[0].dismiss();showNotePropertyPopup();}).setNegativeButton("Hủy",null).create();h[0].show();
	}

	private void applySelectedNoteStyle(String replacementText){
		if(mSelectedNoteInfo==null)return;String text=replacementText==null?mSelectedNoteInfo.contents:replacementText;
		if(core.h2xUpdateFreeText(mSelectedNotePage,mSelectedNoteIndex,text,effectiveNoteFont(),mNoteFontSize,mNoteTextColor,mNoteBackgroundColor,mNoteAlignment,mSelectedNoteInfo.rect)){
			h2xAfterAnnotation(true);MuPDFCore.H2XFreeTextInfo u=core.h2xGetFreeText(mSelectedNotePage,mSelectedNoteIndex);if(u!=null)h2xSelectNote(mSelectedNotePage,u);
		}
	}
	private void editSelectedNoteText(){
		if(mSelectedNoteInfo==null)return;
		final LinearLayout wrap=new LinearLayout(this);wrap.setOrientation(LinearLayout.VERTICAL);wrap.setPadding(dp(12),dp(4),dp(12),0);
		final EditText input=new EditText(this);input.setText(mSelectedNoteInfo.contents);input.setMinLines(4);input.setTextSize(mNoteFontSize);input.setTextColor(Color.WHITE);input.setHintTextColor(Color.GRAY);input.setGravity((mNoteAlignment==1?android.view.Gravity.CENTER_HORIZONTAL:mNoteAlignment==2?android.view.Gravity.RIGHT:android.view.Gravity.LEFT)|android.view.Gravity.CENTER_VERTICAL);input.setSelection(input.getText().length());
		final LinearLayout styleRow=new LinearLayout(this);styleRow.setOrientation(LinearLayout.HORIZONTAL);
		final ImageButton b=notePopupIcon(R.drawable.ic_bold_h2x,mNoteBold?Color.rgb(255,106,0):Color.WHITE),it=notePopupIcon(R.drawable.ic_italic_h2x,mNoteItalic?Color.rgb(255,106,0):Color.WHITE);styleRow.addView(b,new LinearLayout.LayoutParams(0,dp(44),1f));styleRow.addView(it,new LinearLayout.LayoutParams(0,dp(44),1f));
		final Runnable refreshInput=()->{int style=(mNoteBold?android.graphics.Typeface.BOLD:0)|(mNoteItalic?android.graphics.Typeface.ITALIC:0);input.setTypeface(android.graphics.Typeface.create("Times-Roman".equals(mNoteFontName)?android.graphics.Typeface.SERIF:"Courier".equals(mNoteFontName)?android.graphics.Typeface.MONOSPACE:android.graphics.Typeface.SANS_SERIF,style));b.setColorFilter(mNoteBold?Color.rgb(255,106,0):Color.WHITE);it.setColorFilter(mNoteItalic?Color.rgb(255,106,0):Color.WHITE);};
		b.setOnClickListener(v->{mNoteBold=!mNoteBold;refreshInput.run();});it.setOnClickListener(v->{mNoteItalic=!mNoteItalic;refreshInput.run();});refreshInput.run();wrap.addView(input,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(150)));wrap.addView(styleRow,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(44)));
		new AlertDialog.Builder(this).setTitle(mSelectedNoteInfo.callout?"Sửa ghi chú mũi tên":"Sửa Text Note").setView(wrap).setNegativeButton("Hủy",null).setPositiveButton("Lưu",(d,w)->{applySelectedNoteStyle(input.getText().toString());showNotePropertyPopup();}).show();
	}

	private void resizeSelectedNoteFrame(float factor){
		if(mSelectedNoteInfo==null)return;com.artifex.mupdf.fitz.Rect r=mSelectedNoteInfo.rect;float w=Math.max(60f,(r.x1-r.x0)*factor),h=Math.max(40f,(r.y1-r.y0)*factor);
		h2xCommitNoteRect(mSelectedNotePage,mSelectedNoteIndex,new com.artifex.mupdf.fitz.Rect(r.x0,r.y0,r.x0+w,r.y0+h));showNotePropertyPopup();
	}
	private void deleteSelectedNote(){
		if(mSelectedNoteInfo==null)return;if(core.h2xDeleteFreeText(mSelectedNotePage,mSelectedNoteIndex)){h2xAfterAnnotation(true);h2xClearNoteSelection();mDocView.h2xRefreshPreserveViewport();}
	}

	private void showNoteDialog(final int page,final PointF point){
		final EditText input=new EditText(this);
		input.setHint("Nhập ghi chú...");
		input.setMinLines(3);
		input.setTextSize(mNoteFontSize);
		input.setTextColor(Color.WHITE);
		input.setHintTextColor(Color.GRAY);
		input.setGravity((mNoteAlignment==1?android.view.Gravity.CENTER_HORIZONTAL:mNoteAlignment==2?android.view.Gravity.RIGHT:android.view.Gravity.LEFT)|android.view.Gravity.CENTER_VERTICAL);
		input.setTypeface(android.graphics.Typeface.create(
			"Times-Roman".equals(mNoteFontName)?android.graphics.Typeface.SERIF:
			"Courier".equals(mNoteFontName)?android.graphics.Typeface.MONOSPACE:
			android.graphics.Typeface.SANS_SERIF,
			(mNoteBold?android.graphics.Typeface.BOLD:0) | (mNoteItalic?android.graphics.Typeface.ITALIC:0)));
		new AlertDialog.Builder(this).setTitle("Ghi chú")
			.setMessage("Font: "+noteFontLabel()+"  •  "+((int)mNoteFontSize)+" pt")
			.setView(input).setNegativeButton("Hủy",null)
			.setPositiveButton("Thêm",(d,w)->h2xAfterAnnotation(core.h2xAddFreeText(page,point,input.getText().toString(),effectiveNoteFont(),mNoteFontSize,mNoteTextColor,mNoteBackgroundColor,mNoteAlignment)))
			.show();
	}
	private void showCalloutDialog(final int page,final PointF target,final PointF boxPoint){
		final EditText input=new EditText(this);
		input.setHint("Nhập ghi chú mũi tên...");
		input.setMinLines(2);
		input.setTextSize(mNoteFontSize);
		input.setTextColor(Color.WHITE);
		input.setHintTextColor(Color.GRAY);
		input.setGravity((mNoteAlignment==1?android.view.Gravity.CENTER_HORIZONTAL:mNoteAlignment==2?android.view.Gravity.RIGHT:android.view.Gravity.LEFT)|android.view.Gravity.CENTER_VERTICAL);
		input.setTypeface(android.graphics.Typeface.create(
			"Times-Roman".equals(mNoteFontName)?android.graphics.Typeface.SERIF:
			"Courier".equals(mNoteFontName)?android.graphics.Typeface.MONOSPACE:android.graphics.Typeface.SANS_SERIF,
			(mNoteBold?android.graphics.Typeface.BOLD:0)|(mNoteItalic?android.graphics.Typeface.ITALIC:0)));
		new AlertDialog.Builder(this).setTitle("Ghi chú mũi tên")
			.setMessage("Kéo từ vị trí cần chỉ tới vị trí đặt ghi chú")
			.setView(input).setNegativeButton("Hủy",null)
			.setPositiveButton("Thêm",(d,w)->h2xAfterAnnotation(core.h2xAddFreeTextCallout(page,target,boxPoint,input.getText().toString(),effectiveNoteFont(),mNoteFontSize,mNoteTextColor,mNoteBackgroundColor,mNoteAlignment)))
			.show();
	}

	private void startSaveAs(){
		if(core==null || !core.h2xHasUnsavedChanges()){Toast.makeText(this,"Chưa có thay đổi để lưu",Toast.LENGTH_SHORT).show();return;}
		Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/pdf");
		String name=(mDocTitle==null||mDocTitle.length()==0)?"H2X_Reader_Annotated.pdf":mDocTitle;
		if(!name.toLowerCase(Locale.ROOT).endsWith(".pdf"))name+=".pdf";
		name=name.substring(0,name.length()-4)+"_annotated.pdf";i.putExtra(Intent.EXTRA_TITLE,name);startActivityForResult(i,H2X_SAVE_AS_REQUEST);
	}
	private void saveAnnotatedCopy(Uri destination){
		File tmp=new File(getCacheDir(),"h2x_annotated_"+System.currentTimeMillis()+".pdf");
		try{
			if(!core.h2xSaveToFile(tmp.getAbsolutePath()))throw new IOException("MuPDF save failed");
			InputStream in=new FileInputStream(tmp);OutputStream out=getContentResolver().openOutputStream(destination,"w");
			if(out==null)throw new IOException("Cannot open destination");
			byte[] b=new byte[131072];int n;while((n=in.read(b))>0)out.write(b,0,n);out.flush();out.close();in.close();
			Toast.makeText(this,"Đã lưu bản PDF có chú thích",Toast.LENGTH_LONG).show();
			if(mExitAfterSave){
				mExitAfterSave=false;
				finishToLibrary();
			}
		}catch(Exception e){Log.e(APP,"Save As failed",e);Toast.makeText(this,"Không thể lưu: "+e.getMessage(),Toast.LENGTH_LONG).show();}
		finally{tmp.delete();}
	}

	private void showH2XMoreMenu(View anchor) {
		PopupMenu menu = new PopupMenu(this, anchor);
		menu.getMenu().add("Vừa trang");
		menu.getMenu().add("Vừa chiều rộng");
		menu.getMenu().add("Tìm kiếm");
		menu.getMenu().add("Đi tới trang...");
		menu.getMenu().add(mDocView != null && mDocView.h2xIsHorizontalScrolling() ? "Chuyển sang đọc liên tục" : "Chuyển sang từng trang");
		menu.getMenu().add("Danh sách đánh dấu");
		menu.getMenu().add("Presentation mode");
		menu.getMenu().add("Chia sẻ PDF");
		menu.getMenu().add("Mở bằng ứng dụng khác");
		menu.getMenu().add("Tài khoản GHM");
		menu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
			public boolean onMenuItemClick(MenuItem item) {
				String title = item.getTitle().toString();
				if ("Vừa trang".equals(title)) {
					mDocView.h2xFitPage();
					Toast.makeText(DocumentActivity.this, "Fit Page", Toast.LENGTH_SHORT).show();
					return true;
				}
				if ("Vừa chiều rộng".equals(title)) {
					mDocView.h2xFitWidth();
					Toast.makeText(DocumentActivity.this, "Fit Width", Toast.LENGTH_SHORT).show();
					return true;
				}
				if ("Tìm kiếm".equals(title)) { searchModeOn(); return true; }
				if ("Đi tới trang...".equals(title)) { showGoToPageDialog(); return true; }
				if ("Chuyển sang đọc liên tục".equals(title)) {
					mDocView.h2xSetHorizontalScrolling(false);
					mDocView.h2xSetContinuousVertical(true);
					mDocView.post(() -> mDocView.h2xFitWidth());
					return true;
				}
				if ("Chuyển sang từng trang".equals(title)) {
					mDocView.h2xSetContinuousVertical(false);
					mDocView.h2xSetHorizontalScrolling(true);
					mDocView.post(() -> mDocView.h2xFitPage());
					return true;
				}
				if ("Danh sách đánh dấu".equals(title)) { showBookmarksDialog(); return true; }
				if ("Presentation mode".equals(title)) { enterPresentationMode(); return true; }
				if ("Chia sẻ PDF".equals(title)) { shareCurrentDocument(); return true; }
				if ("Mở bằng ứng dụng khác".equals(title)) { openCurrentDocumentExternally(); return true; }
				if ("Tài khoản GHM".equals(title)) { H2XAuthUi.showAccount(DocumentActivity.this); return true; }
				return false;
			}
		});
		menu.show();
	}


	private int dp(int value) {
		return Math.round(value * getResources().getDisplayMetrics().density);
	}

	/**
	 * Progressive thumbnail navigator. Thumbnails are rendered at low resolution
	 * on a worker thread with MuPDFCore, so opening the panel never blocks the UI.
	 */
	private void showThumbnailNavigator() {
		if (core == null || mDocView == null) return;
		final int pageCount = core.countPages();
		final int currentPage = mDocView.getDisplayedViewIndex();

		LinearLayout shell = new LinearLayout(this);
		shell.setOrientation(LinearLayout.VERTICAL);
		shell.setPadding(dp(12), dp(8), dp(12), dp(8));
		shell.setBackgroundColor(Color.rgb(18, 19, 20));

		TextView hint = new TextView(this);
		hint.setText("Chọn trang • " + (currentPage + 1) + " / " + pageCount);
		hint.setTextColor(Color.WHITE);
		hint.setTextSize(15);
		hint.setPadding(dp(4), dp(2), dp(4), dp(10));
		shell.addView(hint, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

		HorizontalScrollView scroll = new HorizontalScrollView(this);
		scroll.setHorizontalScrollBarEnabled(false);
		LinearLayout row = new LinearLayout(this);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setPadding(dp(2), 0, dp(2), dp(4));
		scroll.addView(row, new HorizontalScrollView.LayoutParams(HorizontalScrollView.LayoutParams.WRAP_CONTENT, HorizontalScrollView.LayoutParams.WRAP_CONTENT));
		shell.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(174)));

		final ArrayList<ImageView> previews = new ArrayList<ImageView>();
		final ArrayList<View> cards = new ArrayList<View>();
		for (int i = 0; i < pageCount; i++) {
			final int page = i;
			LinearLayout card = new LinearLayout(this);
			card.setOrientation(LinearLayout.VERTICAL);
			card.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
			card.setPadding(dp(4), dp(4), dp(4), dp(4));
			LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(dp(104), LinearLayout.LayoutParams.MATCH_PARENT);
			cardLp.setMargins(dp(3), 0, dp(3), 0);
			row.addView(card, cardLp);

			ImageView image = new ImageView(this);
			image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
			image.setBackgroundColor(Color.rgb(38, 39, 41));
			card.addView(image, new LinearLayout.LayoutParams(dp(94), dp(132)));
			previews.add(image);
			cards.add(card);

			TextView label = new TextView(this);
			label.setText(String.valueOf(page + 1));
			label.setTextColor(page == currentPage ? Color.rgb(255, 106, 0) : Color.LTGRAY);
			label.setTextSize(11);
			label.setGravity(android.view.Gravity.CENTER);
			card.addView(label, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(24)));

			card.setOnClickListener(v -> {
				mDocView.pushHistory();
				mDocView.setDisplayedViewIndex(page);
				AlertDialog active = (AlertDialog) shell.getTag();
				if (active != null && active.isShowing()) active.dismiss();
			});
		}

		final AlertDialog dialog = new AlertDialog.Builder(this)
				.setView(shell)
				.setNegativeButton("Đóng", null)
				.create();
		shell.setTag(dialog);
		dialog.setOnShowListener(d -> {
			int targetX = Math.max(0, currentPage * dp(110) - dp(100));
			scroll.post(() -> scroll.smoothScrollTo(targetX, 0));
			new Thread(() -> {
				// Render near the current page first, then progressively expand outward.
				ArrayList<Integer> order = new ArrayList<Integer>();
				order.add(currentPage);
				for (int distance = 1; order.size() < pageCount; distance++) {
					int right = currentPage + distance;
					int left = currentPage - distance;
					if (right < pageCount) order.add(right);
					if (left >= 0) order.add(left);
				}
				for (int page : order) {
					if (!dialog.isShowing()) return;
					try {
						PointF size = core.getPageSize(page);
						if (size == null || size.x <= 0 || size.y <= 0) continue;
						int maxW = dp(90), maxH = dp(128);
						float scale = Math.min((float)maxW / size.x, (float)maxH / size.y);
						int w = Math.max(12, Math.round(size.x * scale));
						int h = Math.max(12, Math.round(size.y * scale));
						Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
						bitmap.eraseColor(Color.WHITE);
						com.artifex.mupdf.fitz.Cookie cookie = new com.artifex.mupdf.fitz.Cookie();
						try { core.drawPage(bitmap, page, w, h, 0, 0, w, h, cookie); }
						finally { cookie.destroy(); }
						runOnUiThread(() -> {
							if (dialog.isShowing()) previews.get(page).setImageBitmap(bitmap);
							else bitmap.recycle();
						});
					} catch (Throwable ignored) { }
				}
			}, "H2X-thumb-render").start();
		});
		dialog.show();
	}

	private void showGoToPageDialog() {
		if (core == null || mDocView == null) return;
		final EditText input = new EditText(this);
		input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
		input.setSingleLine(true);
		input.setHint("1 - " + core.countPages());
		int pad = (int)(20 * getResources().getDisplayMetrics().density);
		android.widget.FrameLayout box = new android.widget.FrameLayout(this);
		box.setPadding(pad, 0, pad, 0);
		box.addView(input);
		new AlertDialog.Builder(this)
				.setTitle("Đi tới trang")
				.setView(box)
				.setNegativeButton("Hủy", null)
				.setPositiveButton("Đi", (dialog, which) -> {
					try {
						int page = Integer.parseInt(input.getText().toString().trim());
						page = Math.max(1, Math.min(core.countPages(), page));
						mDocView.pushHistory();
						mDocView.setDisplayedViewIndex(page - 1);
					} catch (Exception e) {
						Toast.makeText(DocumentActivity.this, "Số trang không hợp lệ", Toast.LENGTH_SHORT).show();
					}
				}).show();
	}

	private void showBookmarksDialog() {
		if (mDocKey == null || core == null) return;
		SharedPreferences prefs = getPreferences(Context.MODE_PRIVATE);
		ArrayList<Integer> pages = new ArrayList<Integer>();
		String prefix = "bookmark:" + mDocKey + ":";
		for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
			if (entry.getKey().startsWith(prefix) && Boolean.TRUE.equals(entry.getValue())) {
				try { pages.add(Integer.parseInt(entry.getKey().substring(prefix.length()))); } catch (Exception ignored) {}
			}
		}
		Collections.sort(pages);
		if (pages.isEmpty()) {
			Toast.makeText(this, "Chưa có trang nào được đánh dấu", Toast.LENGTH_SHORT).show();
			return;
		}
		String[] labels = new String[pages.size()];
		for (int i = 0; i < pages.size(); i++) labels[i] = "Trang " + (pages.get(i) + 1);
		new AlertDialog.Builder(this)
				.setTitle("Trang đã đánh dấu")
				.setItems(labels, (dialog, which) -> {
					mDocView.pushHistory();
					mDocView.setDisplayedViewIndex(pages.get(which));
				})
				.setNegativeButton("Đóng", null)
				.show();
	}

	private void enterPresentationMode() {
		mPresentationMode = true;
		// A presentation should always begin with a clean, centred full-page view.
		if (mDocView != null) {
			mDocView.h2xFitPage();
			mDocView.h2xSetHorizontalScrolling(true);
		}
		hideButtons();
		getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		View decor = getWindow().getDecorView();
		decor.setSystemUiVisibility(
				View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
				View.SYSTEM_UI_FLAG_FULLSCREEN |
				View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
				View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
				View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
				View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
	}

	private void exitPresentationMode() {
		if (!mPresentationMode) return;
		mPresentationMode = false;
		View decor = getWindow().getDecorView();
		decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
		getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		if(mDocView!=null){mDocView.h2xSetHorizontalScrolling(false);mDocView.post(() -> mDocView.h2xFitWidth());}
	}

	private void rememberInH2XLibrary() {
		if (mDocKey == null) return;
		try {
			final String prefsName = "h2x_reader_library";
			final String keyRecents = "recent_documents";
			SharedPreferences prefs = getSharedPreferences(prefsName, MODE_PRIVATE);
			Set<String> oldRows = new HashSet<>(prefs.getStringSet(keyRecents, new HashSet<>()));
			Set<String> nextRows = new HashSet<>();
			boolean favorite = false;
			for (String row : oldRows) {
				String[] parts = row.split("\\|", -1);
				if (parts.length >= 5) {
					String rowUri = Uri.decode(parts[0]);
					if (mDocKey.equals(rowUri)) {
						favorite = "1".equals(parts[4]);
						continue;
					}
				}
				nextRows.add(row);
			}
			String name = mDocTitle;
			if (name == null || name.trim().isEmpty()) name = mDocNameView == null ? "Document.pdf" : mDocNameView.getText().toString();
			if (name == null || name.trim().isEmpty()) name = "Document.pdf";
			String mime = "application/pdf";
			String encoded = Uri.encode(mDocKey) + "|" + Uri.encode(name) + "|" + Uri.encode(mime) + "|" + System.currentTimeMillis() + "|" + (favorite ? "1" : "0");
			nextRows.add(encoded);
			prefs.edit().putStringSet(keyRecents, nextRows).apply();
		} catch (Exception ignored) {}
	}

	private void shareCurrentDocument() {
		try {
			Uri uri = Uri.parse(mDocKey);
			Intent share = new Intent(Intent.ACTION_SEND);
			share.setType("application/pdf");
			share.putExtra(Intent.EXTRA_STREAM, uri);
			share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
			startActivity(Intent.createChooser(share, "Chia sẻ PDF"));
		} catch (Exception e) { Toast.makeText(this, "Không thể chia sẻ tài liệu này", Toast.LENGTH_SHORT).show(); }
	}

	private void openCurrentDocumentExternally() {
		try {
			Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(mDocKey));
			view.setType("application/pdf");
			view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
			startActivity(Intent.createChooser(view, "Mở bằng ứng dụng khác"));
		} catch (Exception e) { Toast.makeText(this, "Không tìm thấy ứng dụng phù hợp", Toast.LENGTH_SHORT).show(); }
	}

	private void showButtons() {
		if (core == null)
			return;
		if (mPresentationMode)
			exitPresentationMode();
		if (!mButtonsVisible) {
			mButtonsVisible = true;
			// Update page number text and slider
			int index = mDocView.getDisplayedViewIndex();
			updatePageNumView(index);
			mPageSlider.setMax((core.countPages()-1)*mPageSliderRes);
			mPageSlider.setProgress(index * mPageSliderRes);
			if (mTopBarMode == TopBarMode.Search) {
				mSearchText.requestFocus();
				showKeyboard();
			}

			Animation anim = new TranslateAnimation(0, 0, -(mTopBarSwitcher.getHeight() + systemInsets.top), 0);
			anim.setDuration(200);
			anim.setAnimationListener(new Animation.AnimationListener() {
				public void onAnimationStart(Animation animation) {
					mTopBarSwitcher.setVisibility(View.VISIBLE);
				}
				public void onAnimationRepeat(Animation animation) {}
				public void onAnimationEnd(Animation animation) {}
			});
			mTopBarSwitcher.startAnimation(anim);

			anim = new TranslateAnimation(0, 0, mBottomBar.getHeight() + systemInsets.bottom, 0);
			anim.setDuration(200);
			anim.setAnimationListener(new Animation.AnimationListener() {
				public void onAnimationStart(Animation animation) {
					mBottomBar.setVisibility(View.VISIBLE);
				}
				public void onAnimationRepeat(Animation animation) {}
				public void onAnimationEnd(Animation animation) {
					mPageNumberView.setVisibility(View.VISIBLE);
				}
			});
			mBottomBar.startAnimation(anim);
		}
	}

	private void hideButtons() {
		if (mButtonsVisible) {
			mButtonsVisible = false;
			hideKeyboard();

			Animation anim = new TranslateAnimation(0, 0, 0, -(mTopBarSwitcher.getHeight() + systemInsets.top));
			anim.setDuration(200);
			anim.setAnimationListener(new Animation.AnimationListener() {
				public void onAnimationStart(Animation animation) {}
				public void onAnimationRepeat(Animation animation) {}
				public void onAnimationEnd(Animation animation) {
					mTopBarSwitcher.setVisibility(View.INVISIBLE);
				}
			});
			mTopBarSwitcher.startAnimation(anim);

			anim = new TranslateAnimation(0, 0, 0, mBottomBar.getHeight() + systemInsets.bottom);
			anim.setDuration(200);
			anim.setAnimationListener(new Animation.AnimationListener() {
				public void onAnimationStart(Animation animation) {
					mPageNumberView.setVisibility(View.INVISIBLE);
				}
				public void onAnimationRepeat(Animation animation) {}
				public void onAnimationEnd(Animation animation) {
					mBottomBar.setVisibility(View.INVISIBLE);
				}
			});
			mBottomBar.startAnimation(anim);
		}
	}

	private void searchModeOn() {
		if (mTopBarMode != TopBarMode.Search) {
			mTopBarMode = TopBarMode.Search;
			//Focus on EditTextWidget
			mSearchText.requestFocus();
			showKeyboard();
			mActionBar.setVisibility(View.GONE);
			mSearchBar.setVisibility(View.VISIBLE);
		}
	}

	private void searchModeOff() {
		if (mTopBarMode == TopBarMode.Search) {
			mTopBarMode = TopBarMode.Main;
			hideKeyboard();
			mActionBar.setVisibility(View.VISIBLE);
			mSearchBar.setVisibility(View.GONE);
			SearchTaskResult.set(null);
			// Make the ReaderView act on the change to mSearchTaskResult
			// via overridden onChildSetup method.
			mDocView.resetupChildren();
		}
	}

	private void updatePageNumView(int index) {
		if (core == null)
			return;
		mPageNumberView.setText(String.format(Locale.ROOT, "%d / %d", index + 1, core.countPages()));
	}

	private void makeButtonsView() {
		mButtonsView = getLayoutInflater().inflate(R.layout.document_activity, null);
		H2XFonts.apply(mButtonsView);
		mDocNameView = (TextView)mButtonsView.findViewById(R.id.docNameText);
		mPageSlider = (SeekBar)mButtonsView.findViewById(R.id.pageSlider);
		mPageNumberView = (TextView)mButtonsView.findViewById(R.id.pageNumber);
		mSearchButton = (ImageButton)mButtonsView.findViewById(R.id.searchButton);
		mOutlineButton = (ImageButton)mButtonsView.findViewById(R.id.outlineButton);
		mTopBarSwitcher = (ViewAnimator)mButtonsView.findViewById(R.id.switcher);
		mTopBar = (LinearLayout)mButtonsView.findViewById(R.id.topBar);
		mActionBar = (LinearLayout)mButtonsView.findViewById(R.id.actionBar);
		mSearchBar = (LinearLayout)mButtonsView.findViewById(R.id.searchBar);
		mAnnotationBar = mButtonsView.findViewById(R.id.annotationBar);
		mEditBar = mButtonsView.findViewById(R.id.editBar);
		mToolOptionBar=mButtonsView.findViewById(R.id.toolOptionBar); mPenOptions=mButtonsView.findViewById(R.id.penOptions); mHighlightOptions=mButtonsView.findViewById(R.id.highlightOptions); mUnderlineOptions=mButtonsView.findViewById(R.id.underlineOptions); mStrikeOptions=mButtonsView.findViewById(R.id.strikeOptions); mTextOptions=mButtonsView.findViewById(R.id.textOptions); mTopUndo=mButtonsView.findViewById(R.id.topUndo); mTopRedo=mButtonsView.findViewById(R.id.topRedo); mTopSave=mButtonsView.findViewById(R.id.topSave);
		mBottomBar = (LinearLayout)mButtonsView.findViewById(R.id.bottomBar);
		mSearchBack = (ImageButton)mButtonsView.findViewById(R.id.searchBack);
		mSearchFwd = (ImageButton)mButtonsView.findViewById(R.id.searchForward);
		mSearchClose = (ImageButton)mButtonsView.findViewById(R.id.searchClose);
		mSearchText = (EditText)mButtonsView.findViewById(R.id.searchText);
		mLinkButton = (ImageButton)mButtonsView.findViewById(R.id.linkButton);
		mLayoutButton = mButtonsView.findViewById(R.id.layoutButton);
		mBackButton = mButtonsView.findViewById(R.id.backButton);
		mBookmarkButton = (ImageButton)mButtonsView.findViewById(R.id.bookmarkButton);
		mMoreButton = (ImageButton)mButtonsView.findViewById(R.id.moreButton);
		mAnnotationAction = mButtonsView.findViewById(R.id.annotationAction);
		mEditAction = mButtonsView.findViewById(R.id.editAction);
		mMoreAction = mButtonsView.findViewById(R.id.moreAction);
		mTopBarSwitcher.setVisibility(View.INVISIBLE);
		mPageNumberView.setVisibility(View.INVISIBLE);
		mActionBar.setVisibility(View.VISIBLE);
		mTopBar.setVisibility(View.VISIBLE);
		mSearchBar.setVisibility(View.GONE);
		if (mAnnotationBar != null) mAnnotationBar.setVisibility(View.GONE);
		if (mEditBar != null) mEditBar.setVisibility(View.GONE);
		if(mToolOptionBar!=null)mToolOptionBar.setVisibility(View.GONE);
		mBottomBar.setVisibility(View.INVISIBLE);
		bindAnnotationToolbar();
		bindEditToolbar();
		bindToolOptions();
		bindTopEditorActions();
	}

	private void showKeyboard() {
		InputMethodManager imm = (InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
		if (imm != null)
			imm.showSoftInput(mSearchText, 0);
	}

	private void hideKeyboard() {
		InputMethodManager imm = (InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
		if (imm != null)
			imm.hideSoftInputFromWindow(mSearchText.getWindowToken(), 0);
	}

	private void search(int direction) {
		hideKeyboard();
		int displayPage = mDocView.getDisplayedViewIndex();
		SearchTaskResult r = SearchTaskResult.get();
		int searchPage = r != null ? r.pageNumber : -1;
		mSearchTask.go(mSearchText.getText().toString(), direction, displayPage, searchPage);
	}

	@Override
	public boolean onSearchRequested() {
		if (mPresentationMode) return true;
		if (mButtonsVisible && mTopBarMode == TopBarMode.Search) {
			hideButtons();
		} else {
			showButtons();
			searchModeOn();
		}
		return super.onSearchRequested();
	}

	@Override
	public boolean onPrepareOptionsMenu(Menu menu) {
		if (mPresentationMode) return super.onPrepareOptionsMenu(menu);
		if (mButtonsVisible && mTopBarMode != TopBarMode.Search) {
			hideButtons();
		} else {
			showButtons();
			searchModeOff();
		}
		return super.onPrepareOptionsMenu(menu);
	}

	@Override
	protected void onStart() {
		super.onStart();
		H2XAccess.get(this).silentRefreshIfStale();
	}

	@Override
	protected void onStop() {
		super.onStop();
	}


	@Override
	public boolean onKeyDown(int keyCode, KeyEvent event) {
		if (mPresentationMode && mDocView != null) {
			if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_SPACE) {
				mDocView.moveToNext();
				return true;
			}
			if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
				mDocView.moveToPrevious();
				return true;
			}
		}
		return super.onKeyDown(keyCode, event);
	}

	@Override
	public void onBackPressed() {
		requestDocumentExit();
	}
}
