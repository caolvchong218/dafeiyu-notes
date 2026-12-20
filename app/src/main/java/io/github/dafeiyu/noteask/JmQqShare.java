package io.github.dafeiyu.noteask;

import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.core.content.FileProvider;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** A single, visible QQ handoff. The coordinator owns persistent state and the overall timeout. */
final class JmQqShare {
    private static final String QQ = "com.tencent.mobileqq", ID = QQ + ":id/";
    private static final String SEARCH = "搜索框，输入关键词查找联系人";
    private enum Step { NEW, PROFILE, FIND, EDIT, RESULT, CONFIRM, RECEIPT, DONE, STOP }
    private final NoteinAccessService service;
    private final JmQueue.Row row;
    private final String sender, recipient, message;
    private final JmRoute route;
    private String confirmedName;
    private Step step = Step.NEW;
    private long changed, after;
    private boolean maximized, restoredMini;
    private final ShareWindow shareWindow = new ShareWindow();

    // Huawei can briefly publish the first QQ window while JumpActivity is being replaced.
    // Remember only its ID and time. Every action must use fresh nodes from a later tick.
    static final class ShareWindow {
        private int window = -1;
        private long since;
        boolean stable(int id, long now) {
            if (window != id || id < 0 || now < since) {
                window = id;
                since = now;
                return false;
            }
            return now - since >= 400;
        }
    }
    long gestureUntil;
    private File file;
    private StructStat original;

    JmQqShare(NoteinAccessService service, JmQueue.Row row, String sender, String recipient) {
        this(service, row, sender, recipient, null);
    }

    static JmQqShare forText(NoteinAccessService service, String message, String sender, String recipient) {
        return new JmQqShare(service, null, sender, recipient, message == null ? "" : message);
    }

    static JmQqShare forRoute(NoteinAccessService service, JmQueue.Row row, String message, JmRoute route) {
        if (route == null || route.owner || (row == null) == (message == null))
            throw new IllegalArgumentException("仅允许向来源会话回传一条消息或一份文件");
        return new JmQqShare(service, row, route.title, null, message, route);
    }

    private JmQqShare(NoteinAccessService service, JmQueue.Row row, String sender, String recipient, String message) {
        this(service, row, sender, recipient, message, null);
    }

    private JmQqShare(NoteinAccessService service, JmQueue.Row row, String sender, String recipient,
                      String message, JmRoute route) {
        this.service = service;
        this.row = row;
        this.sender = sender;
        this.recipient = recipient;
        this.message = message;
        this.route = route;
    }

    String phase() {
        return switch (step) {
            case NEW, PROFILE -> "正在打开普通 QQ";
            case FIND, EDIT -> route == null ? "正在查找绑定的大号" : "正在核对最近会话";
            case RESULT -> "正在核对联系人";
            case CONFIRM -> message == null ? "正在核对收件人和文件" : "正在核对收件人和回复正文";
            case RECEIPT -> "已点击发送，等待 QQ 确认";
            case DONE -> "QQ 已确认发送";
            case STOP -> "回传已停止，请检查 QQ";
        };
    }

    private void advance(Step next) {
        step = next;
        changed = SystemClock.elapsedRealtime();
        after = changed + (next == Step.RECEIPT ? 180 : 500);
    }

    long nextCheckMs() {
        // During a live text handoff only. Respect each step's own cooldown.
        return Math.max(220, after - SystemClock.elapsedRealtime());
    }

    private static void require(boolean ok, String reason) throws IOException {
        if (!ok) throw new IOException(reason);
    }

    private void permitted() throws IOException {
        require(android.os.Process.myUid() / 100000 == 0
                && JmInbox.enabled(service), "请在主空间启用伴读和远程接收");
        if (route != null) {
            require(!route.owner && route.allowed(service) && sender != null && !sender.trim().isEmpty()
                    && sender.equals(route.title), "来源会话已停用，回传停止");
        } else {
            require(sender != null && !sender.isEmpty() && sender.equals(RootlessInboxStore.boundSender(service))
                    && recipient != null && recipient.matches("[1-9][0-9]{4,12}")
                    && recipient.equals(JmInbox.prefs(service).getString("recipient", "")), "回传绑定已改变，请重新确认");
        }
        require(service.getSystemService(PowerManager.class).isInteractive()
                && !service.getSystemService(KeyguardManager.class).isKeyguardLocked(), "屏幕已锁定，回传停止");
    }

    private void checkFile() throws IOException {
        boolean ready = false;
        for (JmQueue.Row live : JmQueue.rows(service)) {
            if (live.remote && live.id.equals(row.id) && live.token.equals(row.token)
                    && JmQueue.READY.equals(live.state)) ready = true;
        }
        require(ready && file.getCanonicalFile().equals(
                new File(service.getFilesDir().getCanonicalFile(), "resources/pdf/" + file.getName())),
                "回传文件尚未就绪或已更换");
        try (FileInputStream raw = new FileInputStream(file); DataInputStream input = new DataInputStream(raw)) {
            StructStat current = Os.fstat(raw.getFD());
            require(OsConstants.S_ISREG(current.st_mode) && current.st_size >= 64 && current.st_size <= 200L*1024*1024
                    && input.readInt() == 0x25504446 && input.read() == '-', "回传的 PDF 不完整");
            if (original == null) original = current;
            else require(original.st_ino == current.st_ino && original.st_dev == current.st_dev
                    && original.st_size == current.st_size && original.st_mtime == current.st_mtime,
                    "待发送的 PDF 已发生变化");
        } catch (android.system.ErrnoException | java.io.FileNotFoundException e) {
            throw new IOException("无法读取待回传的 PDF", e);
        }
    }

    void start() throws IOException {
        require(step == Step.NEW, "本次回传已经开始，请勿重复启动");
        step = Step.STOP;
        try {
            permitted();
            Intent share = new Intent(Intent.ACTION_SEND).setPackage(QQ)
                    .setClassName(QQ, QQ + ".activity.JumpActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (message != null) {
                require(!message.trim().isEmpty(), "回复正文为空，已停止");
                share.setType("text/plain").putExtra(Intent.EXTRA_TEXT, message);
            } else {
                require(row != null && row.remote && JmQueue.valid(row.id), "只回传 QQ 会话提交的任务");
                file = JmQueue.pdf(service, row.id);
                checkFile();
                Uri uri = FileProvider.getUriForFile(service, service.getPackageName() + ".inbox", file);
                share.setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                share.setClipData(ClipData.newRawUri(file.getName(), uri));
            }
            service.startActivity(share);
            advance(Step.PROFILE);
        } catch (RuntimeException error) {
            throw new IOException("无法打开普通 QQ 分享入口", error);
        }
    }

    boolean tick(AccessibilityNodeInfo root) throws IOException {
        if (step == Step.DONE) return true;
        require(step != Step.NEW && step != Step.STOP, "回传未启动或已停止");
        if (SystemClock.elapsedRealtime() < after || root == null) return false;
        try {
            permitted();
            String pkg = value(root.getPackageName());
            boolean resolver = pkg.equals("com.huawei.android.internal.app") || pkg.equals("android");
            if (step == Step.PROFILE && !resolver) return waiting("没有出现华为 QQ 选择器");
            if (step == Step.FIND && resolver) return waiting("普通 QQ 尚未打开");
            require(step == Step.PROFILE || QQ.equals(pkg),
                    step == Step.RECEIPT ? "已离开 QQ，发送结果不明，请先核对" : "窗口已切换，回传停止");
            if (step == Step.FIND) {
                AccessibilityNodeInfo live = service.getRootInActiveWindow();
                int id = live != null && live.getWindowId() == root.getWindowId()
                        && QQ.equals(value(live.getPackageName())) ? root.getWindowId() : -1;
                if (!shareWindow.stable(id, SystemClock.elapsedRealtime()))
                    return waiting("QQ 分享窗口仍在切换，未选择会话");
            }
            List<AccessibilityNodeInfo> nodes = new ArrayList<>();
            collect(root, pkg, nodes, 0);
            switch (step) {
                case PROFILE -> {
                    AccessibilityNodeInfo normal = one(nodes, n -> "android:id/text1".equals(n.getViewIdResourceName())
                            && text(n).equals("QQ") && description(n).equals("QQ"));
                    if (normal == null) return waiting("无法识别普通 QQ，未选择分身");
                    require(one(nodes, n -> text(n).equals("使用以下方式打开")) != null, "不是华为应用选择器");
                    AccessibilityNodeInfo target = normal;
                    for (int i = 0; i < 3 && target != null && !target.isClickable(); i++) target = target.getParent();
                    require(target != null && target.isClickable() && pkg.equals(value(target.getPackageName()))
                            && target.getWindowId() == normal.getWindowId(), "无法选择普通 QQ");
                    click(normal, true);
                    advance(Step.FIND);
                }
                case FIND, EDIT, RESULT -> search(root, nodes);
                case CONFIRM -> confirm(nodes);
                case RECEIPT -> {
                    require(one(nodes, n -> exact(n, "发送失败") || exact(n, "文件发送失败")) == null,
                            "QQ 报告发送失败，请检查会话");
                    if (receipt(nodes)) {
                        advance(Step.DONE);
                        return true;
                    }
                }
                default -> throw new IOException("回传状态无效");
            }
            return false;
        } catch (IOException error) {
            step = Step.STOP;
            throw error;
        } catch (RuntimeException error) {
            step = Step.STOP;
            throw new IOException("QQ 界面已改变，已停止，请核对发送记录", error);
        }
    }

    private boolean waiting(String reason) throws IOException {
        require(SystemClock.elapsedRealtime() - changed < 3500, reason);
        return false;
    }

    // In Huawei's mini view the virtual QQ list keeps the unscaled row coordinates.
    // The first touch on the blank caption only expands the mini view. Never tap a row there.
    static boolean miniCaption(int screenWidth, int screenHeight, int x, int y, int right, int height, float d) {
        int shown = Math.min(right, screenWidth) - x;
        return d > 0 && screenWidth >= 600*d && screenHeight > screenWidth
                && y >= 32*d && y <= 100*d && height >= screenHeight / 2
                && x >= screenWidth * .60 && shown >= 120*d && shown <= screenWidth * .38;
    }

    private boolean fullScreen(AccessibilityNodeInfo root, List<AccessibilityNodeInfo> nodes) throws IOException {
        Rect screen = service.getSystemService(android.view.WindowManager.class).getMaximumWindowMetrics().getBounds();
        Rect r = new Rect();
        root.getBoundsInScreen(r);
        float d = service.getResources().getDisplayMetrics().density;
        if (r.left <= 2*d && Math.abs(r.right-screen.right) <= 2*d && r.height() >= screen.height() * .80)
            return true;
        if (step == Step.FIND && !maximized && !restoredMini
                && "HUAWEI".equalsIgnoreCase(android.os.Build.MANUFACTURER)
                && miniCaption(screen.width(),screen.height(),r.left,r.top,r.right,r.height(),d)
                && one(nodes, n -> exact(n,"最近转发")) != null) {
            active(root);
            AccessibilityNodeInfo live = service.getRootInActiveWindow();
            Rect now = new Rect();
            if (live != null) live.getBoundsInScreen(now);
            require(live != null && live.getWindowId() == root.getWindowId() && QQ.equals(value(live.getPackageName()))
                    && now.equals(r), "QQ 小窗已切换，未选择会话");
            restoredMini = true;
            gesture(r.left + 64*d, r.top + 8*d);
            changed = SystemClock.elapsedRealtime();
            after = changed + 1100;
            return false;
        }
        return waiting("请将 QQ 分享页展开为全屏，未选择会话");
    }

    private void search(AccessibilityNodeInfo root, List<AccessibilityNodeInfo> nodes) throws IOException {
        if(step==Step.FIND&&!maximized){
            var full=one(nodes,n->"androidhwext:id/hw_multiwindow_maximize_window".equals(n.getViewIdResourceName())&&"全屏".equals(description(n)));
            if(full!=null){maximized=true;click(full,true);changed=SystemClock.elapsedRealtime();after=changed+1300;return;}
        }
        AccessibilityNodeInfo box = one(nodes, n -> description(n).startsWith(SEARCH)
                && "android.widget.EditText".contentEquals(value(n.getClassName())));
        if (box == null) { waiting("未找到 QQ 联系人搜索框"); return; }
        if (!fullScreen(root, nodes)) return;
        if (route != null) {
            require(step == Step.FIND && (text(box).isEmpty() || box.isShowingHintText()),
                    "当前不在原始最近会话列表，未选择会话");
            Rect window = new Rect();
            root.getBoundsInScreen(window);
            AccessibilityNodeInfo target = one(nodes, n -> recentRow(n, window));
            if (target == null) { waiting("最近会话中未找到可见的目标，已停止回传"); return; }
            click(target, true);
            advance(Step.CONFIRM);
            return;
        }
        if (step == Step.RESULT) {
            require(text(box).equals(recipient), "搜索号码已改变，未选择联系人");
            String prefix = sender + " (" + recipient + ") 来自分组:";
            AccessibilityNodeInfo result = one(nodes, n -> "android.widget.Button".equals(value(n.getClassName()))
                    && description(n).startsWith(prefix));
            if (result == null) { waiting("没有找到号码与名称均匹配的唯一好友"); return; }
            click(result, true);
            advance(Step.CONFIRM);
            return;
        }
        require(text(box).isEmpty() || box.isShowingHintText(), "搜索框已有内容，未覆盖");
        if (!box.isEditable() || !box.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT)) {
            if (step == Step.EDIT) { waiting("无法进入联系人搜索输入框"); return; }
            click(box, true);
            advance(Step.EDIT);
            return;
        }
        active(box);
        require(text(box).isEmpty() || box.isShowingHintText(), "搜索内容已变化");
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, recipient);
        require(box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args), "未能填写绑定的 QQ 号码");
        advance(Step.RESULT);
    }

    // The horizontal shortcut strip may repeat the same name. Only the full-width rows below it
    // expose the observed private/group distinction. A missing or ambiguous row is never guessed.
    private static final Pattern GROUP_SUFFIX = Pattern.compile("[，,][1-9][0-9]*人(?:[，,]当前聊天)?");
    private static final Pattern RESERVED_SUFFIX = Pattern.compile("[，,](?:[0-9]+人|当前聊天)$");
    static boolean matchesRecent(String title, boolean group, String shown) {
        if (title == null || title.trim().isEmpty() || shown == null || !shown.startsWith(title)) return false;
        String suffix = shown.substring(title.length());
        if (group) return GROUP_SUFFIX.matcher(suffix).matches();
        // A contact name ending in one of QQ's labels could otherwise match a different chat.
        return !RESERVED_SUFFIX.matcher(title).find()
                && (suffix.isEmpty() || "，当前聊天".equals(suffix) || ",当前聊天".equals(suffix));
    }

    static boolean fullWidthRow(int width, int left, int right, int height, float density) {
        if (width <= 0 || density <= 0 || left < 0 || right > width || right <= left) return false;
        return left <= 2 * density && width - right <= 2 * density
                && height >= 40 * density && height <= 88 * density;
    }

    private boolean recentRow(AccessibilityNodeInfo node, Rect window) {
        if (!"android.widget.Button".contentEquals(value(node.getClassName())) || node.isClickable()
                || !matchesRecent(sender, route.group, description(node))) return false;
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        return window.contains(r) && fullWidthRow(window.width(), r.left - window.left,
                r.right - window.left, r.height(), service.getResources().getDisplayMetrics().density);
    }

    // QQ may append a local conflict counter immediately before the file extension.
    static boolean matchesPdfName(String name, String shown) {
        if (name == null || shown == null || !name.endsWith(".pdf") || name.length() <= 4) return false;
        return name.equals(shown) || shown.matches(Pattern.quote(name.substring(0, name.length() - 4))
                + "\\([1-9][0-9]{0,2}\\)\\.pdf");
    }

    private boolean sameMessage(String value) {
        return message != null && message.replace("\r\n", "\n").equals(value.replace("\r\n", "\n"));
    }

    private boolean textPreview(AccessibilityNodeInfo n) {
        return value(n.getViewIdResourceName()).isEmpty() && "android.widget.TextView".equals(value(n.getClassName()))
                && sameMessage(text(n)) && sameMessage(description(n));
    }

    private void confirm(List<AccessibilityNodeInfo> nodes) throws IOException {
        if (one(nodes, n -> id(n, "kbs") && "发送给".equals(text(n))) == null) {
            waiting("未出现 QQ 发送确认框");
            return;
        }
        AccessibilityNodeInfo name = one(nodes, n -> id(n, "f9d"));
        AccessibilityNodeInfo attachment = one(nodes, n -> id(n, "kbs") && !"发送给".equals(text(n)));
        AccessibilityNodeInfo send = one(nodes, n -> id(n, "send_btn"));
        require(name != null && sender.equals(text(name)), "收件人名称不一致，未发送");
        AccessibilityNodeInfo preview;
        if (message != null) {
            preview = one(nodes, this::textPreview);
            require(attachment == null && preview != null, "回复正文不一致，未发送");
        } else {
            require(attachment != null && matchesPdfName(file.getName(), text(attachment)), "待发送文件名不一致，未发送");
            confirmedName = text(attachment);
            preview = attachment;
        }
        require(send != null && "android.widget.Button".equals(value(send.getClassName()))
                && send.isClickable() && "发送".equals(text(send)) && !receipt(nodes), "QQ 发送按钮或确认框异常");
        if (message == null) checkFile();
        permitted();
        active(name);
        active(preview);
        active(send);
        require(sender.equals(text(name)) && (message != null ? textPreview(preview) : confirmedName.equals(text(preview)))
                && "发送".equals(text(send))
                && id(send, "send_btn"), "确认信息已变化，未发送");
        advance(Step.RECEIPT); // Never issue another send, even when the action returns false.
        require(send.performAction(AccessibilityNodeInfo.ACTION_CLICK), "发送动作未能确认，请先检查 QQ 记录");
    }

    private boolean receipt(List<AccessibilityNodeInfo> nodes) throws IOException {
        AccessibilityNodeInfo title = one(nodes, n -> id(n, "3xa"));
        if (title == null) {
            if (message != null) return false;
            // An explicit, transient QQ result dialog may precede the chat.
            for (AccessibilityNodeInfo n : nodes)
                if (exact(n, "已发送") || exact(n, "对方已成功接收文件") || exact(n, "发送成功")) return true;
            return false;
        }
        require(sender.equals(text(title)), "QQ 已进入其他会话，回传结果未确认");
        if (message != null) return textReceipt(nodes);
        // In the chat, only a status inside the latest outgoing card of this specific file counts.
        // The inspected client reports e.g. “612B / 已发送” in k73 beside kbs under wo2.
        AccessibilityNodeInfo latest = null;
        int bottom = -1;
        for (AccessibilityNodeInfo n : nodes) {
            if (!id(n, "kbs") || confirmedName == null || !confirmedName.equals(text(n))) continue;
            AccessibilityNodeInfo card = n.getParent();
            if (card == null || !id(card, "wo2")) continue;
            Rect bounds = new Rect();
            card.getBoundsInScreen(bounds);
            if (bounds.bottom > bottom) { latest = card; bottom = bounds.bottom; }
        }
        if (latest == null) return false;
        Rect cardBounds = new Rect(), header = new Rect(), screen = new Rect();
        latest.getBoundsInScreen(cardBounds);
        title.getBoundsInScreen(header);
        var window = title.getWindow();
        if (window == null) return false;
        window.getBoundsInScreen(screen);
        if (cardBounds.centerX() <= (header.left + screen.right) / 2) return false;
        for (int i = 0; i < latest.getChildCount(); i++) {
            AccessibilityNodeInfo status = latest.getChild(i);
            if (status == null || !status.isVisibleToUser() || !id(status, "k73")) continue;
            String line = text(status).trim();
            int sep = line.lastIndexOf('/');
            String label = line.substring(sep + 1).trim();
            if (label.equals("已发送") || label.equals("对方已成功接收文件")) return true;
        }
        return false;
    }

    /** Only the last message row in the bound chat may confirm the exact outgoing text. */
    private boolean textReceipt(List<AccessibilityNodeInfo> nodes) {
        AccessibilityNodeInfo last = null;
        int bottom = -1;
        Rect bounds = new Rect();
        for (AccessibilityNodeInfo n : nodes) {
            if (!id(n, "p60")) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.bottom > bottom) { last = n; bottom = bounds.bottom; }
        }
        if (last == null) return false;
        AccessibilityNodeInfo rowRoot = last.getParent();
        if (rowRoot == null || !id(rowRoot, "root")) return false;
        Rect rowBounds = new Rect();
        rowRoot.getBoundsInScreen(rowBounds);
        last.getBoundsInScreen(bounds);
        if (bounds.isEmpty() || bounds.centerX() <= rowBounds.centerX()) return false;
        for (AccessibilityNodeInfo n : nodes) {
            if (!id(n, "mjy") || !sameMessage(text(n))) continue;
            AccessibilityNodeInfo p = n.getParent();
            for (int depth = 0; depth < 8 && p != null; depth++, p = p.getParent()) {
                if (p.equals(last)) return true;
            }
        }
        return false;
    }

    private void active(AccessibilityNodeInfo node) throws IOException {
        require(node.refresh() && node.isEnabled() && node.isVisibleToUser(), "目标控件已消失或不可操作");
        for (var w : service.getWindows()) if (w.isActive() && w.getId() == node.getWindowId()) return;
        throw new IOException("活动窗口已改变，回传停止");
    }

    private void click(AccessibilityNodeInfo node, boolean allowGesture) throws IOException {
        String expected = description(node);
        active(node);
        require(expected.equals(description(node)), "联系人控件已变化");
        boolean chooser=step==Step.PROFILE&&"QQ".equals(description(node))&&"QQ".equals(text(node));
        if (!allowGesture && node.isClickable()&&node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
        // Some QQ builds expose the search field and contact row as virtual, non-clickable children.
        // Never click their nearest clickable ancestor: it spans the entire overlay.
        require(allowGesture && (chooser||QQ.equals(value(node.getPackageName()))), "当前 QQ 控件不支持点击");
        Rect bounds = new Rect(), visible = new Rect();
        node.getBoundsInScreen(bounds);
        AccessibilityNodeInfo current = service.getRootInActiveWindow();
        require(current != null && current.getWindowId() == node.getWindowId()
                && value(node.getPackageName()).equals(value(current.getPackageName())), "QQ 窗口已切换");
        current.getBoundsInScreen(visible);
        require(!bounds.isEmpty() && visible.contains(bounds), "联系人控件被遮挡，未点击");
        boolean maximize = "androidhwext:id/hw_multiwindow_maximize_window".equals(node.getViewIdResourceName())
                && "全屏".equals(description(node));
        if (route != null && step == Step.FIND && !maximize)
            require(recentRow(node, visible), "最近会话位置或类型已变化，未点击");
        gesture(bounds.exactCenterX(), bounds.exactCenterY());
    }

    private void gesture(float x, float y) throws IOException {
        Path tap = new Path();
        tap.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(tap, 0, 65)).build();
        gestureUntil = SystemClock.elapsedRealtime() + 700;
        require(service.dispatchGesture(gesture, null, null), "无法选择指定联系人");
    }

    private static boolean id(AccessibilityNodeInfo n, String suffix) {
        return (ID + suffix).equals(n.getViewIdResourceName());
    }
    private static String value(CharSequence s) { return s == null ? "" : s.toString(); }
    private static String text(AccessibilityNodeInfo n) { return value(n.getText()); }
    private static String description(AccessibilityNodeInfo n) { return value(n.getContentDescription()); }
    private static boolean exact(AccessibilityNodeInfo n, String s) {
        return s.equals(text(n)) || s.equals(description(n));
    }
    private static AccessibilityNodeInfo one(List<AccessibilityNodeInfo> nodes, Predicate<AccessibilityNodeInfo> match)
            throws IOException {
        AccessibilityNodeInfo result = null;
        for (AccessibilityNodeInfo node : nodes) if (match.test(node)) {
            require(result == null, "存在多个匹配项，回传停止");
            result = node;
        }
        return result;
    }
    private static void collect(AccessibilityNodeInfo n, String pkg, List<AccessibilityNodeInfo> nodes, int depth)
            throws IOException {
        if (n == null) return;
        require(depth <= 50 && nodes.size() < 1800, "QQ 界面内容超出预期，已停止");
        if (n.isVisibleToUser() && pkg.equals(value(n.getPackageName()))) nodes.add(n);
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), pkg, nodes, depth + 1);
    }
}
