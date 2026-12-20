package io.github.dafeiyu.noteask;

import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.InputType;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Offline reader for locally published resources. No external URI or path is accepted. */
public final class JmReader extends AppCompatActivity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private PdfRenderer renderer; // Created, used and closed on the worker only.
    private String id;
    private File file;
    private int index, pages;
    private boolean busy;
    private PageView page;
    private TextView status, position;
    private TextView previous, next;
    private View share;
    private JmSeries directory;
    private boolean resumed;
    private String offered="";
    private String adjacent(int step){return directory==null?"":directory.adjacent(id,step);}
    void preloadChanged(){offered="";maybePreload();}
    void maybePreload(){
        if(!resumed||directory==null||busy||isFinishing()||isDestroyed())return;
        String nextId=directory.preload(id,index,pages,JmSeries.auto(this));
        if(nextId.isEmpty()||nextId.equals(offered))return;
        offered=nextId;JmChapters.preload(this,nextId);
    }
    @Override protected void onResume(){super.onResume();resumed=true;maybePreload();}
    @Override protected void onPause(){resumed=false;super.onPause();}
    private void switchChapter(String selected,int start){
        if(selected.isEmpty()||selected.equals(id)||isFinishing()||isDestroyed())return;
        JmChapters.request(this,selected,()->{
            if(!resumed||isFinishing()||isDestroyed())return;
            Intent read=new Intent(this,JmReader.class).putExtra("id",selected);
            if(start>=0)read.putExtra("start_page",start);
            startActivity(read);finish();overridePendingTransition(0,0);
        });
    }

    @Override protected void onCreate(Bundle state) {
        if(FishTheme.dark(this))setTheme(R.style.FishNight);
        super.onCreate(state);Palette.window(this);
        id = getIntent().getStringExtra("id");
        if (!JmQueue.valid(id)) { finish(); return; }
        file = JmQueue.pdf(this, id);directory=JmSeries.read(this,id);
        BackgroundControl.hideOwnCards(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(FishTheme.surface(this));
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            var bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        LinearLayout header = Ui.row(this);
        header.setPadding(dp(6), dp(4), dp(12), dp(4));
        TextView back = Palette.label(this, "‹", 30);
        back.setContentDescription("返回");
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> finish());
        header.addView(back, dp(48), dp(48));
        TextView title = Palette.label(this, JmInbox.SAMPLE.equals(id) ? "本地测试文档" : "JM" + id, 18);
        title.setTypeface(null, Typeface.BOLD);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if(directory!=null){
            var chapters=Palette.action(this,JmChapters.label(directory,id),v->showDirectory());
            chapters.setContentDescription("章节目录");header.addView(chapters);
        }
        share = Ui.button(this, "分享 PDF", v -> shareFile());
        header.addView(share);
        root.addView(header);

        FrameLayout stage = new FrameLayout(this);
        stage.setBackgroundColor(FishTheme.base(this));
        page = new PageView();
        stage.addView(page, new FrameLayout.LayoutParams(-1, -1));
        status = Palette.label(this, "正在打开…", 15);
        status.setPadding(dp(18), dp(10), dp(18), dp(10));
        status.setBackground(Ui.bg(FishTheme.surface(this), 12, this));
        status.setGravity(Gravity.CENTER);
        stage.addView(status, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout footer = Ui.row(this);
        footer.setPadding(dp(12), dp(5), dp(12), dp(5));
        previous = Ui.button(this, "上一页", v -> load(index - 1));
        next = Ui.button(this, "下一页", v -> load(index + 1));
        position = Palette.label(this, "—", 15);
        position.setGravity(Gravity.CENTER);
        position.setMinHeight(dp(48));
        position.setOnClickListener(v -> jump());
        footer.addView(previous);
        footer.addView(position, new LinearLayout.LayoutParams(0, -2, 1));
        footer.addView(next);
        root.addView(footer);
        controls();
        setContentView(root);
        int saved=getSharedPreferences("jm_reading", MODE_PRIVATE).getInt(id, 0);
        int start=state!=null?state.getInt("pageIndex",saved):getIntent().getIntExtra("start_page",saved);
        page.post(() -> {
            load(start);
            if(state==null&&directory!=null&&getIntent().getBooleanExtra("chapters",false))showDirectory();
        });
    }
    private void showDirectory(){JmChapters.show(this,directory,id,selected->switchChapter(selected,-1));}

    private int dp(int value) { return Ui.dp(this, value); }

    private void controls() {
        boolean ready = !busy && pages > 0;
        boolean before=ready&&index==0&&!adjacent(-1).isEmpty();
        boolean after=ready&&index==pages-1&&!adjacent(1).isEmpty();
        previous.setText(before?"上一章":"上一页");next.setText(after?"下一章":"下一页");
        previous.setEnabled(ready && (index > 0||before));
        next.setEnabled(ready && (index + 1 < pages||after));
        share.setEnabled(ready);
        position.setEnabled(ready && pages > 1);
    }

    private void load(int requested) {
        if (busy || isFinishing() || isDestroyed()) return;
        if(pages>0&&requested<0){switchChapter(adjacent(-1),Integer.MAX_VALUE);return;}
        if(pages>0&&requested>=pages){switchChapter(adjacent(1),0);return;}
        if(pages>0&&requested==index)return;
        busy = true;
        controls();
        status.setText("正在打开…");
        status.setVisibility(View.VISIBLE);
        int width = Math.max(1, page.getWidth()), height = Math.max(1, page.getHeight());
        worker.execute(() -> {
            try {
                if (renderer == null) {
                    if (!file.isFile() || file.length() <= 0 || file.length() > 200L * 1024 * 1024)
                        throw new IOException();
                    ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
                    try { renderer = new PdfRenderer(fd); }
                    catch (IOException | RuntimeException | OutOfMemoryError e) { fd.close(); throw e; }
                }
                int count = renderer.getPageCount();
                if (count < 1) throw new IOException();
                int target = Math.max(0, Math.min(requested, count - 1));
                Bitmap image;
                try (PdfRenderer.Page source = renderer.openPage(target)) {
                    int w = source.getWidth(), h = source.getHeight();
                    if (w < 1 || h < 1) throw new IOException();
                    double fit = Math.min((double) width / w, (double) height / h);
                    double limit = Math.min(4096d / Math.max(w, h), Math.sqrt(5_000_000d / w / h));
                    double scale = Math.min(limit, fit * 1.7);
                    image = Bitmap.createBitmap(Math.max(1, (int) (w * scale)),
                            Math.max(1, (int) (h * scale)), Bitmap.Config.ARGB_8888);
                    image.eraseColor(Color.WHITE);
                    source.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                }
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) { image.recycle(); return; }
                    index = target;
                    pages = count;
                    page.show(image);
                    getSharedPreferences("jm_reading", MODE_PRIVATE).edit().putInt(id, index).apply();
                    position.setText((index + 1) + " / " + count);
                    position.setContentDescription("第 " + (index + 1) + " 页，共 " + count + " 页，点击跳转");
                    status.setVisibility(View.GONE);
                    busy = false;
                    controls();maybePreload();
                });
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    busy = false;
                    controls();
                    if (pages == 0) status.setText("无法打开 PDF，请返回资源中心检查文件。");
                    else {
                        status.setVisibility(View.GONE);
                        Toast.makeText(this, "本页加载失败，请稍后重试", Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void jump() {
        EditText input = Palette.input(this, "输入 1 至 " + pages + " 的页码", 1);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSingleLine();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("跳转到")
                .setView(input).setNegativeButton("取消", null).setPositiveButton("跳转", null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int n = 0;
            try { n = Integer.parseInt(input.getText().toString()); }
            catch (NumberFormatException ignored) { /* Show an inline error below. */ }
            if (n <= 0 || n > pages) { input.setError("页码应在 1 至 " + pages + " 之间"); return; }
            dialog.dismiss();
            load(n - 1);
        });
    }

    private void shareFile() {
        try {
            if (!file.isFile()) throw new IllegalStateException();
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".inbox", file);
            Intent send = new Intent(Intent.ACTION_SEND).setType("application/pdf")
                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri(file.getName(), uri));
            startActivity(Intent.createChooser(send, "分享 PDF"));
        } catch (RuntimeException error) {
            Toast.makeText(this, "无法分享，请检查文件和接收应用", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onSaveInstanceState(Bundle out){
        if(pages>0)out.putInt("pageIndex",index);
        super.onSaveInstanceState(out);
    }
    @Override protected void onDestroy() {
        worker.execute(() -> { if (renderer != null) renderer.close(); });
        worker.shutdown();
        super.onDestroy();
    }

    private final class PageView extends View {
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF rect = new RectF();
        private Bitmap image;
        private float zoom = 1, x, y;
        private boolean multi;
        private final ScaleGestureDetector pinch;
        private final GestureDetector gesture;

        PageView() {
            super(JmReader.this);
            setClickable(true);
            setContentDescription("双击或双指缩放，放大后拖动，原始大小时左右滑动翻页");
            pinch = new ScaleGestureDetector(getContext(), new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) {
                    scaleTo(zoom * d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                    return true;
                }
            });
            pinch.setQuickScaleEnabled(false);
            gesture = new GestureDetector(getContext(), new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent event) { return true; }
                @Override public boolean onDoubleTap(MotionEvent event) {
                    scaleTo(zoom > 1 ? 1 : 2.5f, event.getX(), event.getY());
                    return true;
                }
                @Override public boolean onScroll(MotionEvent start, MotionEvent end, float dx, float dy) {
                    if (!multi && zoom > 1) { x -= dx; y -= dy; invalidate(); }
                    return true;
                }
                @Override public boolean onFling(MotionEvent start, MotionEvent end, float vx, float vy) {
                    if (!multi && zoom == 1 && Math.abs(vx) > Math.max(Math.abs(vy), dp(180)))
                        load(index + (vx < 0 ? 1 : -1));
                    return true;
                }
            });
        }

        void show(Bitmap bitmap) {
            image = bitmap;
            zoom = 1;
            x = y = 0;
            invalidate();
        }

        private void scaleTo(float value, float focusX, float focusY) {
            float newZoom = Math.max(1, Math.min(5, value));
            x += (focusX - getWidth() / 2f - x) * (1 - newZoom / zoom);
            y += (focusY - getHeight() / 2f - y) * (1 - newZoom / zoom);
            zoom = newZoom;
            invalidate();
        }

        @Override public boolean performClick() {
            super.performClick();
            scaleTo(zoom > 1 ? 1 : 2.5f, getWidth() / 2f, getHeight() / 2f);
            return true;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (image == null) return false;
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) multi = false;
            if (event.getPointerCount() > 1) multi = true;
            pinch.onTouchEvent(event);
            gesture.onTouchEvent(event);
            return true;
        }

        @Override protected void onDraw(Canvas canvas) {
            if (image == null) return;
            float fit = Math.min((float) getWidth() / image.getWidth(), (float) getHeight() / image.getHeight());
            float w = image.getWidth() * fit * zoom, h = image.getHeight() * fit * zoom;
            float mx = Math.max(0, (w - getWidth()) / 2), my = Math.max(0, (h - getHeight()) / 2);
            x = Math.max(-mx, Math.min(mx, x));
            y = Math.max(-my, Math.min(my, y));
            float left = (getWidth() - w) / 2 + x, top = (getHeight() - h) / 2 + y;
            rect.set(left, top, left + w, top + h);
            canvas.drawBitmap(image, null, rect, paint);
        }
    }
}
