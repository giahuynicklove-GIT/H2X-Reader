package com.artifex.mupdf.viewer;

import com.artifex.mupdf.fitz.SeekableInputStream;
import com.artifex.mupdf.fitz.PDFAnnotation;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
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
	private View mMoreAction;
	private boolean mPresentationMode = false;
	private static final int H2X_SAVE_AS_REQUEST = 7004;
	private ReaderView.H2XAnnotationMode mH2XAnnotationMode = ReaderView.H2XAnnotationMode.NONE;
	private float[] mH2XAnnotationColor = new float[]{1.0f,0.42f,0.0f};
	private Uri mSourceUri;
	private boolean mExitAfterSave = false;
	private View mAnnotationBar;
	private int mAnnotationSessionEdits = 0;
	private View mNoteFormatBar;
	private String mNoteFontName = "Helvetica";
	private float mNoteFontSize = 14f;
	private boolean mNoteBold = false;
	private boolean mNoteItalic = false;
	private float[] mNoteTextColor = new float[]{1f,1f,1f};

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
				if (!mButtonsVisible) {
					showButtons();
				} else {
					if (mTopBarMode == TopBarMode.Main)
						hideButtons();
				}
			}

			@Override
			protected void onDocMotion() {
				hideButtons();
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

		mDocView.h2xSetAnnotationListener(new ReaderView.H2XAnnotationListener() {
			@Override public void onInk(int page, PointF[] points) { h2xAfterAnnotation(core.h2xAddInk(page,points,mH2XAnnotationColor,2.2f)); }
			@Override public void onMarkup(int page, ReaderView.H2XAnnotationMode mode, PointF start, PointF end) {
				int type=PDFAnnotation.TYPE_HIGHLIGHT; float[] c=new float[]{1.0f,0.85f,0.15f};
				if(mode==ReaderView.H2XAnnotationMode.UNDERLINE){type=PDFAnnotation.TYPE_UNDERLINE;c=mH2XAnnotationColor;}
				else if(mode==ReaderView.H2XAnnotationMode.STRIKEOUT){type=PDFAnnotation.TYPE_STRIKE_OUT;c=new float[]{1.0f,0.18f,0.18f};}
				h2xAfterAnnotation(core.h2xAddMarkup(page,start,end,type,c));
			}
			@Override public void onNote(int page, PointF point) { showNoteDialog(page,point); }
		});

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
		mSearchBack.setColorFilter(Color.argb(255, 128, 128, 128));
		mSearchFwd.setColorFilter(Color.argb(255, 128, 128, 128));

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
			public void onClick(View v) {
				showThumbnailNavigator();
			}
		});

		if (mBackButton != null) mBackButton.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { requestDocumentExit(); } });
		if (mBookmarkButton != null) mBookmarkButton.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { toggleBookmark(); } });
		if (mAnnotationAction != null) mAnnotationAction.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { enterAnnotationToolbar(); } });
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
					Toast.makeText(DocumentActivity.this, "Tài liệu này không có mục lục", Toast.LENGTH_SHORT).show();
					return;
				}
				boolean outlineTruncated = false;
				if (mFlatOutline == null) {
					mFlatOutline = core.getOutline();
					outlineTruncated = core.wasOutlineTruncated();
				}
				if (mFlatOutline == null || mFlatOutline.isEmpty()) {
					Toast.makeText(DocumentActivity.this, "Tài liệu này không có mục lục", Toast.LENGTH_SHORT).show();
					return;
				}
				Intent intent = new Intent(DocumentActivity.this, OutlineActivity.class);
				Bundle bundle = new Bundle();
				bundle.putInt("POSITION", mDocView.getDisplayedViewIndex());
				bundle.putSerializable("OUTLINE", mFlatOutline);
				intent.putExtra("PALLETBUNDLE", Pallet.sendBundle(bundle));
				startActivityForResult(intent, OUTLINE_REQUEST);
				if (outlineTruncated)
					Toast.makeText(DocumentActivity.this, "Mục lục quá dài, đã rút gọn", Toast.LENGTH_SHORT).show();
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
		super.onDestroy();
	}

	private void setButtonEnabled(ImageButton button, boolean enabled) {
		button.setEnabled(enabled);
		button.setColorFilter(enabled ? Color.argb(255, 255, 255, 255) : Color.argb(255, 128, 128, 128));
	}

	private void setLinkHighlight(boolean highlight) {
		mLinkHighlight = highlight;
		// LINK_COLOR tint
		mLinkButton.setColorFilter(highlight ? Color.argb(0xFF, 0xFF, 0x6A, 0x00) : Color.argb(0xFF, 255, 255, 255));
		// Inform pages of the change.
		mDocView.setLinksEnabled(highlight);
	}

	private void updateBookmarkTint(int page) {
		if (mBookmarkButton == null || mDocKey == null) return;
		boolean saved = getPreferences(Context.MODE_PRIVATE).getBoolean("bookmark:" + mDocKey + ":" + page, false);
		mBookmarkButton.setColorFilter(saved ? Color.rgb(255, 106, 0) : Color.WHITE);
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
		if(!ok){ Log.w(APP,"Annotation was not committed"); mDocView.refresh(); return; }
		mAnnotationSessionEdits++;
		mDocView.refresh();
	}
	private void setAnnotationMode(ReaderView.H2XAnnotationMode mode){
		mH2XAnnotationMode=mode;
		if(mDocView!=null)mDocView.h2xSetAnnotationMode(mode);
		if(mNoteFormatBar!=null)mNoteFormatBar.setVisibility(mode==ReaderView.H2XAnnotationMode.NOTE?View.VISIBLE:View.GONE);
	}

	private void bindAnnotationToolbar(){
		View draw=mButtonsView.findViewById(R.id.annotDraw);
		View highlight=mButtonsView.findViewById(R.id.annotHighlight);
		View underline=mButtonsView.findViewById(R.id.annotUnderline);
		View strike=mButtonsView.findViewById(R.id.annotStrike);
		View note=mButtonsView.findViewById(R.id.annotNote);
		View color=mButtonsView.findViewById(R.id.annotColor);
		View undo=mButtonsView.findViewById(R.id.annotUndo);
		View redo=mButtonsView.findViewById(R.id.annotRedo);
		View exit=mButtonsView.findViewById(R.id.annotExit);

		draw.setOnClickListener(v -> setAnnotationMode(ReaderView.H2XAnnotationMode.INK));
		highlight.setOnClickListener(v -> setAnnotationMode(ReaderView.H2XAnnotationMode.HIGHLIGHT));
		underline.setOnClickListener(v -> setAnnotationMode(ReaderView.H2XAnnotationMode.UNDERLINE));
		strike.setOnClickListener(v -> setAnnotationMode(ReaderView.H2XAnnotationMode.STRIKEOUT));
		note.setOnClickListener(v -> setAnnotationMode(ReaderView.H2XAnnotationMode.NOTE));
		color.setOnClickListener(v -> showAnnotationColorDialog());
		undo.setOnClickListener(v -> {
			if(core.h2xUndo()){
				if(mAnnotationSessionEdits>0)mAnnotationSessionEdits--;
				mDocView.refresh();
			}
		});
		redo.setOnClickListener(v -> {
			if(core.h2xRedo()){
				mAnnotationSessionEdits++;
				mDocView.refresh();
			}
		});
		exit.setOnClickListener(v -> confirmLeaveAnnotationMode());
	}

	private void enterAnnotationToolbar(){
		if(core==null || !core.h2xCanAnnotate()){
			Toast.makeText(this,"PDF này không cho phép chú thích",Toast.LENGTH_LONG).show();
			return;
		}
		mAnnotationSessionEdits=0;
		if(mAnnotationBar!=null)mAnnotationBar.setVisibility(View.VISIBLE);
		if(mDocView!=null)mDocView.h2xSetLiveInkColor(Color.rgb(255,106,0));
		setAnnotationMode(ReaderView.H2XAnnotationMode.INK);
	}

	private void closeAnnotationToolbar(){
		setAnnotationMode(ReaderView.H2XAnnotationMode.NONE);
		if(mAnnotationBar!=null)mAnnotationBar.setVisibility(View.GONE);
		if(mNoteFormatBar!=null)mNoteFormatBar.setVisibility(View.GONE);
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
				mDocView.refresh();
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
		if(mPresentationMode){
			exitPresentationMode();
			showButtons();
			return;
		}
		if(mH2XAnnotationMode!=ReaderView.H2XAnnotationMode.NONE){
			closeAnnotationToolbar();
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


	private String noteFontLabel(){
		if("Times-Roman".equals(mNoteFontName))return "Serif";
		if("Courier".equals(mNoteFontName))return "Mono";
		return "Sans";
	}
	private void refreshNoteFormatBar(){
		if(mButtonsView==null)return;
		TextView f=(TextView)mButtonsView.findViewById(R.id.noteFont);
		TextView s=(TextView)mButtonsView.findViewById(R.id.noteSize);
		TextView b=(TextView)mButtonsView.findViewById(R.id.noteBold);
		TextView i=(TextView)mButtonsView.findViewById(R.id.noteItalic);
		if(f!=null)f.setText(noteFontLabel());
		if(s!=null)s.setText(((int)mNoteFontSize)+" pt");
		if(b!=null)b.setTextColor(mNoteBold?Color.rgb(255,106,0):Color.WHITE);
		if(i!=null)i.setTextColor(mNoteItalic?Color.rgb(255,106,0):Color.WHITE);
	}
	private void bindNoteFormatBar(){
		if(mButtonsView==null)return;
		View f=mButtonsView.findViewById(R.id.noteFont), s=mButtonsView.findViewById(R.id.noteSize),
		     b=mButtonsView.findViewById(R.id.noteBold), i=mButtonsView.findViewById(R.id.noteItalic),
		     c=mButtonsView.findViewById(R.id.noteTextColor);
		if(f!=null)f.setOnClickListener(v->{if("Helvetica".equals(mNoteFontName))mNoteFontName="Times-Roman";else if("Times-Roman".equals(mNoteFontName))mNoteFontName="Courier";else mNoteFontName="Helvetica";refreshNoteFormatBar();});
		if(s!=null)s.setOnClickListener(v->{if(mNoteFontSize<14)mNoteFontSize=14;else if(mNoteFontSize<18)mNoteFontSize=18;else if(mNoteFontSize<24)mNoteFontSize=24;else mNoteFontSize=12;refreshNoteFormatBar();});
		if(b!=null)b.setOnClickListener(v->{mNoteBold=!mNoteBold;refreshNoteFormatBar();});
		if(i!=null)i.setOnClickListener(v->{mNoteItalic=!mNoteItalic;refreshNoteFormatBar();});
		if(c!=null)c.setOnClickListener(v->showAnnotationColorDialog());
		refreshNoteFormatBar();
	}

	private void showAnnotationMenu(View anchor){
		if(core==null || !core.h2xCanAnnotate()){Toast.makeText(this,"PDF này không cho phép chú thích",Toast.LENGTH_LONG).show();return;}
		PopupMenu menu=new PopupMenu(this,anchor);
		String[] items={"Vẽ tay","Highlight","Underline","Gạch ngang","Sticky note","Đổi màu bút","Undo","Redo","Xong / quay lại đọc","Lưu bản sao..."};
		for(String s:items)menu.getMenu().add(s);
		menu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener(){public boolean onMenuItemClick(MenuItem item){
			String t=item.getTitle().toString();
			if("Vẽ tay".equals(t)){setAnnotationMode(ReaderView.H2XAnnotationMode.INK);return true;}
			if("Highlight".equals(t)){setAnnotationMode(ReaderView.H2XAnnotationMode.HIGHLIGHT);return true;}
			if("Underline".equals(t)){setAnnotationMode(ReaderView.H2XAnnotationMode.UNDERLINE);return true;}
			if("Gạch ngang".equals(t)){setAnnotationMode(ReaderView.H2XAnnotationMode.STRIKEOUT);return true;}
			if("Sticky note".equals(t)){setAnnotationMode(ReaderView.H2XAnnotationMode.NOTE);return true;}
			if("Đổi màu bút".equals(t)){showAnnotationColorDialog();return true;}
			if("Undo".equals(t)){if(core.h2xUndo())mDocView.refresh();else Toast.makeText(DocumentActivity.this,"Không có thao tác Undo",Toast.LENGTH_SHORT).show();return true;}
			if("Redo".equals(t)){if(core.h2xRedo())mDocView.refresh();else Toast.makeText(DocumentActivity.this,"Không có thao tác Redo",Toast.LENGTH_SHORT).show();return true;}
			if("Xong / quay lại đọc".equals(t)){setAnnotationMode(ReaderView.H2XAnnotationMode.NONE);return true;}
			if("Lưu bản sao...".equals(t)){startSaveAs();return true;}
			return false;
		}});
		menu.show();
	}
	private void showAnnotationColorDialog(){
		final String[] names={"Cam H2X","Đỏ","Vàng","Xanh lá","Xanh dương","Tím","Đen","Trắng"};
		final float[][] colors={{1f,.42f,0f},{1f,.18f,.18f},{1f,.82f,.12f},{.15f,.72f,.42f},{.18f,.48f,1f},{.62f,.28f,.88f},{.05f,.05f,.05f},{1f,1f,1f}};
		new AlertDialog.Builder(this).setTitle("Chọn màu").setItems(names,(d,w)->{
			mH2XAnnotationColor=colors[w];mNoteTextColor=colors[w];
			int c=Color.rgb((int)(colors[w][0]*255),(int)(colors[w][1]*255),(int)(colors[w][2]*255));
			if(mDocView!=null)mDocView.h2xSetLiveInkColor(c);
			View dot=mButtonsView.findViewById(R.id.annotColor); if(dot instanceof TextView)((TextView)dot).setTextColor(c);
			View noteDot=mButtonsView.findViewById(R.id.noteTextColor); if(noteDot instanceof TextView)((TextView)noteDot).setTextColor(c);
		}).show();
	}
	private void showNoteDialog(final int page,final PointF point){
		final EditText input=new EditText(this);
		input.setHint("Nhập ghi chú...");
		input.setMinLines(3);
		input.setTextSize(mNoteFontSize);
		input.setTextColor(Color.WHITE);
		input.setHintTextColor(Color.GRAY);
		input.setTypeface(android.graphics.Typeface.create(
			"Times-Roman".equals(mNoteFontName)?android.graphics.Typeface.SERIF:
			"Courier".equals(mNoteFontName)?android.graphics.Typeface.MONOSPACE:
			android.graphics.Typeface.SANS_SERIF,
			(mNoteBold?android.graphics.Typeface.BOLD:0) | (mNoteItalic?android.graphics.Typeface.ITALIC:0)));
		new AlertDialog.Builder(this).setTitle("Ghi chú")
			.setMessage("Font: "+noteFontLabel()+"  •  "+((int)mNoteFontSize)+" pt")
			.setView(input).setNegativeButton("Hủy",null)
			.setPositiveButton("Thêm",(d,w)->h2xAfterAnnotation(core.h2xAddFreeText(page,point,input.getText().toString(),mNoteFontName,mNoteFontSize,mNoteTextColor)))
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
		menu.getMenu().add("Đi tới trang...");
		menu.getMenu().add(mDocView != null && mDocView.h2xIsHorizontalScrolling() ? "Chuyển sang cuộn dọc" : "Chuyển sang cuộn ngang");
		menu.getMenu().add("Danh sách đánh dấu");
		menu.getMenu().add("Presentation mode");
		menu.getMenu().add("Chia sẻ PDF");
		menu.getMenu().add("Mở bằng ứng dụng khác");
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
				if ("Đi tới trang...".equals(title)) { showGoToPageDialog(); return true; }
				if ("Chuyển sang cuộn dọc".equals(title)) {
					mDocView.h2xSetHorizontalScrolling(false);
					Toast.makeText(DocumentActivity.this, "Cuộn dọc", Toast.LENGTH_SHORT).show();
					return true;
				}
				if ("Chuyển sang cuộn ngang".equals(title)) {
					mDocView.h2xSetHorizontalScrolling(true);
					Toast.makeText(DocumentActivity.this, "Cuộn ngang", Toast.LENGTH_SHORT).show();
					return true;
				}
				if ("Danh sách đánh dấu".equals(title)) { showBookmarksDialog(); return true; }
				if ("Presentation mode".equals(title)) { enterPresentationMode(); return true; }
				if ("Chia sẻ PDF".equals(title)) { shareCurrentDocument(); return true; }
				if ("Mở bằng ứng dụng khác".equals(title)) { openCurrentDocumentExternally(); return true; }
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
		Toast.makeText(this, "Presentation mode • chạm để thoát", Toast.LENGTH_SHORT).show();
	}

	private void exitPresentationMode() {
		if (!mPresentationMode) return;
		mPresentationMode = false;
		View decor = getWindow().getDecorView();
		decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
		getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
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
		mNoteFormatBar = mButtonsView.findViewById(R.id.noteFormatBar);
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
		mMoreAction = mButtonsView.findViewById(R.id.moreAction);
		mTopBarSwitcher.setVisibility(View.INVISIBLE);
		mPageNumberView.setVisibility(View.INVISIBLE);
		mActionBar.setVisibility(View.VISIBLE);
		mTopBar.setVisibility(View.VISIBLE);
		mSearchBar.setVisibility(View.GONE);
		if (mAnnotationBar != null) mAnnotationBar.setVisibility(View.GONE);
		if (mNoteFormatBar != null) mNoteFormatBar.setVisibility(View.GONE);
		mBottomBar.setVisibility(View.INVISIBLE);
		bindAnnotationToolbar();
		bindNoteFormatBar();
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
