package com.hv.desktop;

import android.animation.*;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.Settings;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.text.*;
import android.view.*;
import android.view.animation.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.text.Collator;
import java.util.*;
import java.util.concurrent.*;

public class ShoreActivity extends Activity {
    // Color constants
    static final int INK = 0xff102824;
    static final int PAPER = 0xfff6f8f2;
    static final int MINT = 0xffbeecbd;
    static final int MUTED = 0xffa5c4b9;
    static final int FOG = 0xff52685f;
    
    // UI components
    private static final int REQUEST_WALLPAPER = 100;
    FrameLayout root;
    Wallpaper wallpaper;
    LinearLayout home, drawer, shelf;
    private LinearLayout drawerHeader, drawerBody;
    private int navigationBarBottom;
    private boolean darkNavigationIcons;
    TextView command, count, resultCount, clearSearch;
    EditText search;
    GridView library;
    ShoreDock dock;
    
    // State
    final FrameLayout[] cells = new FrameLayout[8];
    private final String[] lockedIds = new String[cells.length];
    final LinkedList<String> recentIds = new LinkedList<>();
    private DrawerUsage drawerUsage;
    private boolean drawerOrderDirty;
    private List<Entry> catalog = Collections.emptyList();
    List<Entry> apps = new ArrayList<>(), filtered = new ArrayList<>();
    final Map<String, Entry> index = new HashMap<>();
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    boolean open, drag, fromShelf, loading = true;
    int hot = -1, generation;
    String moving;
    float downX, downY;
    boolean drawerGestureStartedAtTop;
    
    static class Entry {
        String id, name;
        Drawable icon;
        Bitmap drawerIcon;
        
        Entry(String id, String name, Drawable icon) {
            this.id = id;
            this.name = name;
            this.icon = icon;
        }

        Entry(ResolveInfo info, PackageManager pm) {
            id = new ComponentName(info.activityInfo.packageName, info.activityInfo.name).flattenToString();
            name = info.loadLabel(pm).toString();
            icon = info.loadIcon(pm);
        }
    }
    
    private CharSequence clockFormat(String hoursAndMinutes) {
        SpannableString format = new SpannableString(hoursAndMinutes + ":ss");
        format.setSpan(new android.text.style.RelativeSizeSpan(0.5f),
                hoursAndMinutes.length(), format.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return format;
    }

    // Utility methods
    int d(float n) {
        return Math.round(getResources().getDisplayMetrics().density * n);
    }
    
    // 屏幕尺寸检测
    private boolean isLandscape() {
        return getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }
    
    private int getScreenWidthDp() {
        return getResources().getConfiguration().screenWidthDp;
    }
    
    private int getScreenHeightDp() {
        return getResources().getConfiguration().screenHeightDp;
    }
    
    private boolean isTablet() {
        return getScreenWidthDp() >= 600;
    }
    
    private boolean isLargeTablet() {
        return getScreenWidthDp() >= 840;
    }
    
    private boolean isCompactHeight() {
        return getScreenHeightDp() < 500;
    }
    
    LinearLayout column() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }
    
    TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }
    
    GradientDrawable bg(int color, int radius) {
        GradientDrawable b = new GradientDrawable();
        b.setColor(color);
        b.setCornerRadius(d(radius));
        return b;
    }
    
    void pad(View v, int x, int y) {
        v.setPadding(d(x), d(y), d(x), d(y));
    }
    
    void grow(LinearLayout l, View v) {
        l.addView(v, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
    }
    
    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        // Enable high refresh rate (up to 120Hz)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Window window = getWindow();
                WindowManager.LayoutParams params = window.getAttributes();
                params.preferredDisplayModeId = getHighestRefreshRateMode();
                window.setAttributes(params);
            } catch (Exception e) {
                // Fallback if high refresh rate not supported
            }
        }
        
        // Setup window
        Window window = getWindow();
        window.setStatusBarColor(INK);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 28) window.setNavigationBarDividerColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) window.setNavigationBarContrastEnforced(false);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false);
        androidx.core.view.WindowCompat.getInsetsController(window, window.getDecorView())
                .setAppearanceLightNavigationBars(false);
        
        // Setup root with hardware acceleration
        root = new FrameLayout(this);
        // 移除背景色，由 wallpaper 覆盖，减少过度绘制
        // Let the renderer cache children independently.
        setContentView(root);
        
        // Restore recent app history.
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        for (int i = 0; i < lockedIds.length; i++) {
            lockedIds[i] = prefs.getString("lockedRecent:" + i, null);
        }
        String savedRecent = prefs.getString("recentApps", "");
        if (!savedRecent.isEmpty()) recentIds.addAll(Arrays.asList(savedRecent.split(";")));
        
        drawerUsage = new DrawerUsage(getSharedPreferences("drawer_usage", MODE_PRIVATE),
                System.currentTimeMillis());
        makeHome();
        makeDrawer();
        restoreWallpaper();
        dock.bind(null);
        IntentFilter packages = new IntentFilter();
        packages.addAction(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addDataScheme("package");
        androidx.core.content.ContextCompat.registerReceiver(this, packageChanges, packages,
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            int safeTypes = androidx.core.view.WindowInsetsCompat.Type.systemBars()
                    | androidx.core.view.WindowInsetsCompat.Type.displayCutout();
            androidx.core.graphics.Insets safe = insets.getInsets(safeTypes);
            androidx.core.graphics.Insets ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime());
            
            int gutter = homeGutter();
            int contentLeft = safe.left + gutter;
            int contentRight = safe.right + gutter;
            home.setPadding(contentLeft, safe.top + d(10), contentRight, safe.bottom + d(10));
            // Keep the header background edge to edge. Only its contents use the side insets.
            drawerHeader.setPadding(contentLeft, safe.top + d(4), contentRight, d(4));
            drawerBody.setPadding(contentLeft, d(4), contentRight,
                    d(4) + Math.max(safe.bottom, ime.bottom));
            navigationBarBottom = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom;
            updateNavigationIcons();
            return androidx.core.view.WindowInsetsCompat.CONSUMED;
        });
        androidx.core.view.ViewCompat.requestApplyInsets(root);
        root.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot) position(progress);
        });
        root.setOnDragListener((v, e) -> handleDrag(e));
    }
    
    private static final String USAGE_PROMPT_SHOWN = "usageAccessPromptShown";
    private boolean usagePromptChecked;

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus || usagePromptChecked || isFinishing() || isDestroyed()) return;
        usagePromptChecked = true;
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        if (prefs.getBoolean(USAGE_PROMPT_SHOWN, false) || hasUsageAccess()) return;

        new AlertDialog.Builder(this)
                .setTitle("同步最近应用")
                .setMessage("开启使用情况访问权限后，应用库可以按最近使用排序，从系统最近任务切回的应用也会计入桌面的「最近应用」。你可以跳过，稍后在桌面右上角菜单开启。")
                .setNegativeButton("暂不开启", null)
                .setPositiveButton("去设置", (dialog, which) -> openUsageAccessSettings())
                .show();
        prefs.edit().putBoolean(USAGE_PROMPT_SHOWN, true).apply();
    }

    private boolean hasUsageAccess() {
        AppOpsManager appOps = getSystemService(AppOpsManager.class);
        if (appOps == null) return false;
        int mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED || (mode == AppOpsManager.MODE_DEFAULT
                && checkSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS)
                == PackageManager.PERMISSION_GRANTED);
    }

    private void openUsageAccessSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        } catch (ActivityNotFoundException | SecurityException ex) {
            toast("请在系统设置中开启使用情况访问权限");
        }
    }

    private int getHighestRefreshRateMode() {
        Display display = getWindowManager().getDefaultDisplay();
        Display.Mode current = display.getMode();
        float bestRate = 0;
        int bestModeId = 0;
        for (Display.Mode mode : display.getSupportedModes()) {
            if (mode.getPhysicalWidth() != current.getPhysicalWidth()
                    || mode.getPhysicalHeight() != current.getPhysicalHeight()) continue;
            float rate = mode.getRefreshRate();
            if (rate > bestRate && rate <= 120f) {
                bestRate = rate;
                bestModeId = mode.getModeId();
            }
        }
        return bestModeId;
    }
    private int homeGutter() {
        if (isLandscape() && isCompactHeight()) return d(16);
        if (isLargeTablet()) return d(80);
        if (isTablet()) return d(40);
        return d(isLandscape() ? 24 : 8);
    }

    void makeHome(){
        home=column();
        wallpaper = new Wallpaper();
        home.setBackground(wallpaper);
        root.addView(home);
        
        home.setPadding(homeGutter(), d(10), homeGutter(), d(10));
        boolean landscape = isLandscape();
        boolean compactLandscape = landscape && isCompactHeight();

        // Simplified header - only settings button
        LinearLayout title=new LinearLayout(this);
        title.setGravity(Gravity.CENTER_VERTICAL);
        home.addView(title,-1,d(48));
        
        // Empty space
        View spacer = new View(this);
        title.addView(spacer,new LinearLayout.LayoutParams(0,-2,1));
        
        // Settings button
        TextView more=text("•••",20,MUTED);
        more.setGravity(17);
        more.setContentDescription("桌面选项");
        title.addView(more,d(48),d(48));
        more.setOnClickListener(v->{
            PopupMenu menu=new PopupMenu(this,v);
            menu.getMenu().add(0, 0, 0, "选择默认桌面");
            menu.getMenu().add(0, 1, 1, "使用情况访问权限");
            
            SubMenu wallpaperMenu = menu.getMenu().addSubMenu(0, 2, 2, "墙纸");
            wallpaperMenu.add(0, 200, 0, "恢复默认墙纸");
            wallpaperMenu.add(0, 201, 1, "从相册选择");
            
            menu.setOnMenuItemClickListener(item->{
                int id = item.getItemId();
                if (id == 0) {
                    try {
                        startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
                    } catch (ActivityNotFoundException ex) {
                        toast("请在系统设置中选择默认桌面");
                    }
                    return true;
                }
                if (id == 1) {
                    openUsageAccessSettings();
                    return true;
                }
                if (id == 2) {
                    // 墙纸父菜单项，不处理（只展开子菜单）
                    return false;
                }
                if (id == 200) {
                    restoreDefaultWallpaper();
                    return true;
                }
                if (id == 201) {
                    pickWallpaperFromGallery();
                    return true;
                }
                return false;
            });
            menu.show();
        });
        
        // 横屏使用左右分栏
        if (landscape) {
            // 创建水平容器
            LinearLayout mainContent = new LinearLayout(this);
            mainContent.setOrientation(LinearLayout.HORIZONTAL);
            grow(home, mainContent);
            
            // 左侧：时钟区域
            LinearLayout leftPane = column();
            leftPane.setGravity(Gravity.CENTER);
            mainContent.addView(leftPane, new LinearLayout.LayoutParams(0, -1, 1f));
            
            TextClock clock=new TextClock(this);
            clock.setFormat12Hour(clockFormat("h:mm"));
            clock.setFormat24Hour(clockFormat("HH:mm"));
            clock.setTextSize(compactLandscape ? 42 : 70);
            clock.setTypeface(Typeface.create("sans-serif-light",0));
            clock.setTextColor(PAPER);
            clock.setIncludeFontPadding(false);
            clock.setGravity(Gravity.CENTER);
            leftPane.addView(clock);
            
            TextClock date=new TextClock(this);
            date.setFormat12Hour("M月d日  EEEE");
            date.setFormat24Hour("M月d日  EEEE");
            date.setTextColor(MUTED);
            date.setTextSize(compactLandscape ? 13 : 15);
            date.setGravity(Gravity.CENTER);
            leftPane.addView(date);
            
            // 右侧：最近应用区域
            LinearLayout rightPane = column();
            int fourColumns = 4 * appColumnWidth() + 3 * appColumnGap();
            int paneWidth = Math.min(fourColumns, d(getScreenWidthDp() * 0.55f));
            mainContent.addView(rightPane, new LinearLayout.LayoutParams(paneWidth, -1));
            
            // 最近应用标题
            LinearLayout meta=new LinearLayout(this);
            meta.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams metaParams=new LinearLayout.LayoutParams(-1,d(32));
            metaParams.topMargin=0;
            rightPane.addView(meta,metaParams);
            TextView label=text("最近应用",14,PAPER);
            meta.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            count=text("最近打开",11,MUTED);
            count.setTypeface(Typeface.MONOSPACE);
            meta.addView(count);
            
            View line=new View(this);
            line.setBackgroundColor(0x447fa698);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,d(1));
            lp.topMargin=d(2);
            lp.bottomMargin=d(4);
            rightPane.addView(line,lp);
            
            shelf=column();
            rightPane.addView(shelf, new LinearLayout.LayoutParams(-1, -2));
            
            // 横屏紧凑：2行4列
            for(int row=0;row<2;row++){
                LinearLayout r=new LinearLayout(this);
                LinearLayout.LayoutParams rowParams=new LinearLayout.LayoutParams(-1, d(compactLandscape ? 68 : 92), 1f);
                if(row>0) rowParams.topMargin=d(4);
                shelf.addView(r,rowParams);
                for(int col=0;col<4;col++){
                    FrameLayout cell=new FrameLayout(this);
                    cells[row*4+col]=cell;
                    LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(0, -1, 1);
                    if (col > 0) cellParams.setMarginStart(appColumnGap());
                    r.addView(cell, cellParams);
                }
            }
        } else {
            // 竖屏上下布局
            makeHomeVertical();
        }
        
        // Larger gap between recent apps and bottom dock.
        FrameLayout footer=new FrameLayout(this);
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(landscape ? d(compactLandscape ? 320 : 400) : -1, d(compactLandscape ? 48 : 56));
        footerParams.gravity = Gravity.CENTER_HORIZONTAL;
        footerParams.topMargin = d(compactLandscape ? 4 : 16);
        home.addView(footer, footerParams);
        dock=new ShoreDock(this);
        footer.addView(dock);
        command=text("",16,INK);
        command.setGravity(17);
        command.setBackground(bg(0xffeadfd1,8));
        footer.addView(command);
        render();
    }
    
    // 垂直布局（原布局逻辑）
    void makeHomeVertical() {
        // Clock section
        LinearLayout hero=column();
        hero.setGravity(Gravity.CENTER_VERTICAL);
        grow(home,hero);
        boolean compact=getResources().getConfiguration().screenHeightDp<520;
        
        TextClock clock=new TextClock(this);
        clock.setFormat12Hour(clockFormat("h:mm"));
        clock.setFormat24Hour(clockFormat("HH:mm"));
        clock.setTextSize(compact?38:70);
        clock.setTypeface(Typeface.create("sans-serif-light",0));
        clock.setTextColor(PAPER);
        clock.setIncludeFontPadding(false);
        hero.addView(clock);
        
        TextClock date=new TextClock(this);
        date.setFormat12Hour("M月d日  EEEE");
        date.setFormat24Hour("M月d日  EEEE");
        date.setTextColor(MUTED);
        date.setTextSize(15);
        hero.addView(date);
        
        // Recent apps section with more breathing room above and below.
        LinearLayout meta=new LinearLayout(this);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams metaParams=new LinearLayout.LayoutParams(-1,d(38));
        metaParams.topMargin=d(20);  // 增加间距从 14dp 到 20dp
        home.addView(meta,metaParams);
        TextView label=text("最近应用",15,PAPER);
        meta.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        count=text("最近打开",12,MUTED);
        count.setTypeface(Typeface.MONOSPACE);
        meta.addView(count);
        
        View line=new View(this);
        line.setBackgroundColor(0x447fa698);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,d(1));
        lp.topMargin=d(10);  // 增加间距从 8dp 到 10dp
        lp.bottomMargin=d(12);  // 增加间距从 10dp 到 12dp
        home.addView(line,lp);
        
        shelf=column();
        home.addView(shelf);
        
        // 根据屏幕尺寸调整网格行列数
        int rows, cols;
        if (isLargeTablet()) {
            rows = 3; cols = 4;  // 大平板：3行4列 = 12格
        } else if (isTablet()) {
            rows = 3; cols = 4;  // 小平板：3行4列 = 12格
        } else if (isLandscape() && isCompactHeight()) {
            rows = 2; cols = 6;  // 横屏矮屏：2行6列 = 12格
        } else {
            rows = 2; cols = 4;  // 手机竖屏：保持2行4列 = 8格
        }
        
        int cellCount = rows * cols;
        if (cells.length != cellCount) {
            // 需要重新创建 cells 数组，但这会影响现有逻辑，暂时保持8格
            rows = 2; cols = 4;
        }
        
        for(int row=0;row<rows;row++){
            LinearLayout r=new LinearLayout(this);
            LinearLayout.LayoutParams rowParams=new LinearLayout.LayoutParams(-1,d(compact?68:92));
            if(row>0) rowParams.topMargin=d(12);
            shelf.addView(r,rowParams);
            for(int col=0;col<cols;col++){
                if(row*cols+col >= cells.length) break;  // 防止越界
                FrameLayout cell=new FrameLayout(this);
                cells[row*cols+col]=cell;
                r.addView(cell,new LinearLayout.LayoutParams(0,-1,1));
            }
        }
    }
    
    private int appColumnWidth() {
        if (isLargeTablet()) return d(85);
        if (isTablet()) return d(80);
        return d(isLandscape() ? 75 : 78);
    }

    private int appColumnGap() {
        return d(4);
    }

    void makeDrawer(){
        drawer=column();
        drawer.setFocusableInTouchMode(true);
        // 抽屉渐变背景 - 从上到下微妙渐变
        drawer.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xecffffff, 0xf8ffffff}));
        root.addView(drawer);
        drawer.setVisibility(View.INVISIBLE);
        
        LinearLayout head = new LinearLayout(this);
        drawerHeader = head;
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundColor(INK);
        drawer.addView(head, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);

        TextView heading = text("应用库", 18, PAPER);
        heading.setSingleLine();
        heading.setTypeface(Typeface.create("sans-serif-medium", 0));
        head.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout field = new LinearLayout(this);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setBackground(bg(0xffe7f1e9, 12));
        boolean landscape = isLandscape();
        int fieldWidth = Math.min(216, getScreenWidthDp() / 3);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(d(fieldWidth), d(48));
        searchParams.setMarginStart(d(8));
        if (landscape) head.addView(field, searchParams);
        View lens=new View(this){final Paint pen=new Paint(1);protected void onDraw(Canvas c){c.save();c.translate(getWidth()/2f,getHeight()/2f);float u=getResources().getDisplayMetrics().density;c.scale(u,u);pen.setColor(FOG);pen.setStrokeWidth(1.8f);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStyle(Paint.Style.STROKE);c.drawCircle(-2,-2,6,pen);c.drawLine(2.5f,2.5f,7,7,pen);c.restore();}};field.addView(lens,d(32),-1);
        search=new EditText(this);search.setSingleLine();search.setBackgroundColor(Color.TRANSPARENT);search.setPadding(0,0,0,0);search.setTextSize(16);search.setTextColor(INK);search.setHintTextColor(FOG);search.setHint("搜索应用");search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);field.addView(search,new LinearLayout.LayoutParams(0,-1,1));
        clearSearch=text("×",23,FOG);clearSearch.setGravity(17);clearSearch.setContentDescription("清除搜索");clearSearch.setOnClickListener(v->search.setText(""));field.addView(clearSearch,d(48),-1);
        
        TextView close = text("⌄", 26, MINT);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("收起应用库");
        close.setOnClickListener(v -> show(false));
        head.addView(close, d(48), d(48));

        drawerBody = column();
        grow(drawer, drawerBody);
        
        LinearLayout meta=new LinearLayout(this);
        meta.setGravity(16);
        drawerBody.addView(meta, -1, d(landscape ? 32 : 48));
        TextView section=text("应用索引",14,INK);
        resultCount=text("",13,FOG);
        resultCount.setTypeface(Typeface.MONOSPACE);
        if (landscape) {
            meta.addView(section, new LinearLayout.LayoutParams(0, -2, 1));
            meta.addView(resultCount);
        } else {
            int sideWidth = Math.round(section.getPaint().measureText("应用索引")) + d(8);
            meta.addView(section, sideWidth, -2);
            meta.addView(field, new LinearLayout.LayoutParams(0, d(48), 1));
            resultCount.setGravity(Gravity.END);
            meta.addView(resultCount, sideWidth, -2);
        }

        View rule=new View(this);
        rule.setBackgroundColor(0xffcfdbd0);
        drawerBody.addView(rule,-1,d(1));
        FrameLayout area=new FrameLayout(this);grow(drawerBody,area);
        
        library=new GridView(this);
        library.setColumnWidth(appColumnWidth());
        library.setNumColumns(GridView.AUTO_FIT);
        library.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        library.setVerticalSpacing(d(10));  // 增加间距从 6dp 到 10dp
        library.setHorizontalSpacing(appColumnGap());  // 添加水平间距
        library.setPadding(0,d(12),0,d(10));  // 增加顶部padding
        library.setClipToPadding(false);
        library.setVerticalScrollBarEnabled(false);
        library.setFriction(0.012f);  // 减少摩擦，更流畅
        library.setVelocityScale(1.8f);  // 增加滑动灵敏度
        library.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);  // 只在有内容时过度滚动
        area.addView(library);
        
        TextView empty=text("",16,FOG);
        empty.setGravity(17);
        area.addView(empty);
        library.setEmptyView(empty);
        library.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return filtered.size(); }
            @Override public Entry getItem(int position) { return filtered.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                AppTile view;
                if (recycled instanceof AppTile) {
                    view = (AppTile) recycled;
                } else {
                    view = new AppTile(false);
                    view.setLayoutParams(new AbsListView.LayoutParams(-1, d(96)));
                }
                view.bind(getItem(position));
                return view;
            }
        });
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){filter();library.setSelection(0);}public void afterTextChanged(Editable e){}});filter();}
    void filter(){String q=search.getText().toString().trim().toLowerCase(Locale.getDefault());filtered=new ArrayList<>();for(Entry e:apps)if(e.name.toLowerCase(Locale.getDefault()).contains(q))filtered.add(e);((BaseAdapter)library.getAdapter()).notifyDataSetChanged();((TextView)library.getEmptyView()).setText(loading?"正在读取应用…":q.isEmpty()?"没有可启动的应用":"没有匹配的应用");resultCount.setText(loading?"":filtered.size()+" 项");clearSearch.setVisibility(search.length()>0?View.VISIBLE:View.GONE);}
    
    private float progress, startProgress;
    private boolean tracking, eligible;
    private VelocityTracker velocity;
    private ValueAnimator settle;
    private final android.view.animation.PathInterpolator fastOutSlowIn = 
            new android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f);

    private int travel() {
        return Math.max(1, root.getHeight());
    }

    private void updateNavigationIcons() {
        // Switch when the light drawer passes under the system buttons.
        boolean dark = navigationBarBottom > 0
                ? drawer.getTranslationY() <= navigationBarBottom * .5f
                : progress >= .5f;
        if (dark == darkNavigationIcons) return;
        darkNavigationIcons = dark;
        Window window = getWindow();
        androidx.core.view.WindowCompat.getInsetsController(window, window.getDecorView())
                .setAppearanceLightNavigationBars(dark);
    }

    private void position(float value) {
        progress = Math.max(0f, Math.min(1f, value));
        int distance = travel();
        drawer.setTranslationY((1f-progress)*distance);
        float scale = 1f-.045f*progress;
        home.setScaleX(scale); home.setScaleY(scale);
        home.setTranslationY(-distance*.035f*progress);
        updateNavigationIcons();
        dock.setDrawerProgress(progress);
    }
    private void stopSettle() {
        if (settle != null) {
            settle.removeAllListeners(); settle.cancel(); settle=null;
        }
    }
    private void finishDrawer(boolean next) {
        position(next ? 1f : 0f);
        drawer.setVisibility(next ? View.VISIBLE : View.INVISIBLE);
        home.setVisibility(next ? View.INVISIBLE : View.VISIBLE);
        updateDrawerOrder();
        if (next) drawer.requestFocus();
        else {
            if (search.length() != 0) search.setText("");
        }
    }
    private void prepareDrawerOpening() {
        updateDrawerOrder();
        library.setSelection(0);
    }

    void show(boolean next) { settleTo(next, 0f); }
    private void settleTo(boolean next, float speed) {
        if (next && !open && progress == 0f) prepareDrawerOpening();
        stopSettle(); open=next;
        if (!next && search.hasFocus()) {
            ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(),0);
            drawer.requestFocus();
        }
        float end=next?1f:0f, distance=Math.abs(end-progress);
        if (distance<.001f || drag || !root.isLaidOut()) { finishDrawer(next); return; }
        
        // 启用硬件加速层以优化动画性能
        drawer.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        home.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        
        drawer.setVisibility(View.VISIBLE); home.setVisibility(View.VISIBLE);
        settle=ValueAnimator.ofFloat(progress,end);
        float ms=Math.min(320f,140f+180f*distance);
        if(speed>0) ms=Math.min(ms,2000f*distance*travel()/speed);
        settle.setDuration(Math.max(100,Math.round(ms))); 
        settle.setInterpolator(fastOutSlowIn);  // 使用 Material Design 标准插值器
        settle.addUpdateListener(a->position((float)a.getAnimatedValue()));
        settle.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){
                // 动画结束后移除硬件层
                drawer.setLayerType(View.LAYER_TYPE_NONE, null);
                home.setLayerType(View.LAYER_TYPE_NONE, null);
                settle=null;
                finishDrawer(next);
            }
        });
        settle.start();
    }

    void launchApp(ComponentName component) {
        LauncherApps launcher = getSystemService(LauncherApps.class);
        launcher.startMainActivity(component, android.os.Process.myUserHandle(), null, null);
        if (open) show(false);
    }

    View tile(Entry entry, boolean pinned) {
        AppTile tile = new AppTile(pinned);
        tile.bind(entry);
        return tile;
    }

    private final class AppTile extends LinearLayout {
        private final ImageView image;
        private final FrameLayout iconContainer;
        private final TextView label;
        private final boolean onHome;
        private final int touchSlop;
        private Entry entry;
        private float touchX, touchY;
        private boolean cancelled;

        AppTile(boolean onHome) {
            super(ShoreActivity.this);
            this.onHome = onHome;
            touchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            
            // 图标容器 - 桌面图标添加立体感
            iconContainer = new FrameLayout(getContext());
            if (onHome) {
                // 桌面图标：移除背景，只保留阴影营造浮起效果
                iconContainer.setElevation(d(3));  // 增加阴影高度
                iconContainer.setTranslationZ(d(1));  // 添加 Z 轴偏移
            }
            
            image = new ImageView(getContext());
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iconContainer.addView(image, -1, -1);
            addView(iconContainer, d(60), d(60));
            
            label = text("", 13, onHome ? PAPER : INK);
            label.setSingleLine();
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setGravity(Gravity.CENTER);
            label.setPadding(d(2), d(4), d(2), 0);
            addView(label, -1, -2);
            
            // 添加水波纹效果
            if (Build.VERSION.SDK_INT >= 21) {
                setForeground(new RippleDrawable(
                        ColorStateList.valueOf(onHome ? 0x20ffffff : 0x20000000),
                        null, null));
            }
            
            setOnClickListener(w -> {
                Entry target = entry;
                try {
                    launchApp(ComponentName.unflattenFromString(target.id));
                    rememberRecent(target.id);
                } catch (ActivityNotFoundException | SecurityException ex) {
                    toast("无法打开此应用");
                    reload();
                }
            });
            setOnLongClickListener(anchor -> showAppMenu(anchor, packageOf(entry.id), entry.id));
        }

        void bind(Entry value) {
            if (entry == value) return;
            cancelPendingInputEvents();
            setPressed(false);
            entry = value;
            setTag(value.id);
            label.setText(value.name);
            setContentDescription(value.name);
            if (!onHome && value.drawerIcon != null) {
                image.setImageBitmap(value.drawerIcon);
                return;
            }
            Drawable icon = value.icon;
            Drawable.ConstantState state = icon == null ? null : icon.getConstantState();
            if (icon == null) image.setImageResource(android.R.drawable.sym_def_app_icon);
            else image.setImageDrawable(state == null ? icon : state.newDrawable(getResources()));
        }

        @Override protected void onMeasure(int width, int height) {
            label.measure(width, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int space = MeasureSpec.getSize(height) - label.getMeasuredHeight() - d(4);
            int side = Math.max(1, Math.min(Math.min(space, d(68)), Math.round(MeasureSpec.getSize(width) * .73f)));
            if (onHome && isLandscape() && isCompactHeight()) side = Math.min(side, d(40));
            if (!onHome) side = Math.min(d(56), Math.round(MeasureSpec.getSize(width) * .73f));
            iconContainer.getLayoutParams().width = side;
            iconContainer.getLayoutParams().height = side;
            super.onMeasure(width, height);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!onHome) return super.onTouchEvent(event);
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                cancelled = false;
                touchX = event.getX();
                touchY = event.getY();
            }
            if (cancelled) return true;
            if (action == MotionEvent.ACTION_POINTER_DOWN
                    || ((action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)
                    && movedPastSlop(event))) {
                cancelled = true;
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.onTouchEvent(cancel);
                cancel.recycle();
                return true;
            }
            return super.onTouchEvent(event);
        }

        private boolean movedPastSlop(MotionEvent event) {
            for (int i = 0; i < event.getHistorySize(); i++) {
                if (pastSlop(event.getHistoricalX(i), event.getHistoricalY(i))) return true;
            }
            return pastSlop(event.getX(), event.getY());
        }

        private boolean pastSlop(float x, float y) {
            float dx = x - touchX, dy = y - touchY;
            return dx * dx + dy * dy > touchSlop * touchSlop;
        }
    }
    boolean showAppMenu(View anchor, String pkg, String launchId) {
        if (pkg == null) return false;
        if (Build.VERSION.SDK_INT < 25) {
            showAppMenu(anchor, pkg, launchId, null, Collections.emptyList());
            return true;
        }
        Object anchorTag = anchor.getTag();
        worker.execute(() -> {
            LauncherApps launcher = getSystemService(LauncherApps.class);
            List<ShortcutInfo> shortcuts = new ArrayList<>();
            try {
                if (launcher != null && launcher.hasShortcutHostPermission()) {
                    LauncherApps.ShortcutQuery query = new LauncherApps.ShortcutQuery()
                            .setPackage(pkg)
                            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                                    | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST);
                    List<ShortcutInfo> published = launcher.getShortcuts(query, android.os.Process.myUserHandle());
                    if (published != null) shortcuts.addAll(published);
                    shortcuts.sort(Comparator.comparingInt(ShortcutInfo::getRank));
                }
            } catch (SecurityException | IllegalStateException ignored) {
                // The default launcher may have changed, or the profile may be locked.
            }
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed() && anchor.isShown()
                        && anchor.isAttachedToWindow() && anchor.hasWindowFocus()
                        && Objects.equals(anchorTag, anchor.getTag())) {
                    showAppMenu(anchor, pkg, launchId, launcher, shortcuts);
                }
            });
        });
        return true;
    }

    private void showAppMenu(View anchor, String pkg, String launchId,
                             LauncherApps launcher, List<ShortcutInfo> shortcuts) {
        PopupMenu popup = new PopupMenu(this, anchor);
        for (ShortcutInfo shortcut : shortcuts) {
            if (!shortcut.isEnabled() || TextUtils.isEmpty(shortcut.getShortLabel())) continue;
            popup.getMenu().add(shortcut.getShortLabel()).setOnMenuItemClickListener(item -> {
                try {
                    launcher.startShortcut(pkg, shortcut.getId(), null, null, android.os.Process.myUserHandle());
                    if (launchId != null) rememberRecent(launchId);
                    else recordDrawerLaunch(pkg);
                } catch (ActivityNotFoundException | SecurityException | IllegalStateException ex) {
                    toast("此快捷操作暂不可用");
                }
                return true;
            });
        }
        if (anchor instanceof AppTile && ((AppTile) anchor).onHome) {
            int slot = recentSlot(anchor);
            if (slot >= 0) {
                boolean locked = Objects.equals(lockedIds[slot], launchId);
                popup.getMenu().add(locked ? "取消锁住" : "锁住").setOnMenuItemClickListener(item -> {
                    if (recentSlot(anchor) != slot) return true;
                    confirmLockRecent(slot, (AppTile) anchor, locked);
                    return true;
                });
            }
        }
        popup.getMenu().add("应用信息").setOnMenuItemClickListener(item -> {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", pkg, null)));
            } catch (ActivityNotFoundException | SecurityException ex) {
                toast("无法打开应用信息");
            }
            return true;
        });
        popup.show();
    }

    private int recentSlot(View tile) {
        for (int i = 0; i < cells.length; i++) {
            if (tile.getParent() == cells[i]) return i;
        }
        return -1;
    }

    private void confirmLockRecent(int slot, AppTile tile, boolean locked) {
        Entry entry = tile.entry;
        String action = locked ? "解除锁定" : "锁住";
        String message = locked
                ? "解除后，这个应用将按最近打开时间重新排列，原位置可以由其他最近应用使用。"
                : "锁住后，这个应用会固定在桌面的当前位置。打开其他应用时，这个位置不会被替换。再次长按图标，选择「取消锁住」即可解除。";
        String expectedId = locked ? entry.id : null;
        new AlertDialog.Builder(this)
                .setTitle(action + "「" + entry.name + "」？")
                .setMessage(message)
                .setNegativeButton(locked ? "保持锁定" : "取消", null)
                .setPositiveButton(action, (dialog, which) -> {
                    if (recentSlot(tile) == slot && Objects.equals(lockedIds[slot], expectedId)) {
                        setLockedRecent(slot, locked ? null : entry.id);
                    } else {
                        toast("图标位置已变化，请重新长按");
                    }
                })
                .show();
    }

    private void setLockedRecent(int slot, String id) {
        lockedIds[slot] = id;
        getPreferences(MODE_PRIVATE).edit().putString("lockedRecent:" + slot, id).apply();
        snapshotDirty = true;
        render();
        writeHomeSnapshot();
    }

    private void removeUnavailableLocks() {
        SharedPreferences.Editor edit = getPreferences(MODE_PRIVATE).edit();
        for (int i = 0; i < lockedIds.length; i++) {
            if (lockedIds[i] != null && !index.containsKey(lockedIds[i])) {
                lockedIds[i] = null;
                edit.remove("lockedRecent:" + i);
            }
        }
        edit.apply();
    }

    private void rememberRecent(String id) {
        launchRevision++;
        promoteRecent(id);
        saveRecents();
        recordDrawerLaunch(packageOf(id));
    }

    void recordDrawerLaunch(String pkg) {
        if (pkg != null && drawerUsage.recordLaunch(pkg)) {
            drawerOrderDirty = true;
        }
    }

    private void updateDrawerOrder() {
        if (!drawerOrderDirty) return;
        drawerOrderDirty = false;
        List<Entry> ordered = new ArrayList<>(catalog);
        ordered.sort((left, right) -> drawerUsage.compare(packageOf(left.id), packageOf(right.id)));
        if (apps.equals(ordered)) return;
        apps = ordered;
        filter();
    }

    private void promoteRecent(String id) {
        String pkg = packageOf(id);
        recentIds.removeIf(old -> packageOf(old).equals(pkg));
        recentIds.addFirst(id);
    }

    private static String packageOf(String id) {
        int separator = id.indexOf('/');
        return separator < 0 ? id : id.substring(0, separator);
    }

    private void saveRecents() {
        snapshotDirty = true;
        while (recentIds.size() > cells.length) recentIds.removeLast();
        getPreferences(MODE_PRIVATE).edit().putString("recentApps", TextUtils.join(";", recentIds)).apply();
    }

    private Entry[] recentSlots() {
        Entry[] slots = new Entry[cells.length];
        Set<String> lockedPackages = new HashSet<>();
        for (int i = 0; i < lockedIds.length; i++) {
            String id = lockedIds[i];
            if (id == null) continue;
            slots[i] = index.get(id);
            lockedPackages.add(packageOf(id));
        }
        int slot = 0;
        for (String id : recentIds) {
            Entry entry = index.get(id);
            if (entry == null || lockedPackages.contains(packageOf(id))) continue;
            while (slot < slots.length && lockedIds[slot] != null) slot++;
            if (slot == slots.length) break;
            slots[slot++] = entry;
        }
        return slots;
    }

    void render() {
        int n = 0;
        Entry[] slots = recentSlots();
        for (int i = 0; i < cells.length; i++) {
            FrameLayout c = cells[i];
            Entry e = slots[i];
            if (!drag && c.getTag() == e && (e == null || c.getChildCount() == 1)) {
                if (e != null) n++;
                continue;
            }
            c.setTag(e);
            c.removeAllViews();
            
            if (e != null) {
                n++;
                c.addView(tile(e, true));
            } else if (drag) {
                TextView plus = text("+", 22, MUTED);
                plus.setGravity(17);
                c.addView(plus);
                
                // Pulsing animation for empty slots during drag
                plus.setAlpha(0.5f);
                ObjectAnimator pulse = ObjectAnimator.ofFloat(plus, "alpha", 0.5f, 1f, 0.5f);
                pulse.setDuration(1000);
                pulse.setRepeatCount(ObjectAnimator.INFINITE);
                pulse.setInterpolator(new AccelerateDecelerateInterpolator());
                pulse.start();
            }
            
            // Smooth color transition for cells
            int targetColor = drag ? (hot == i ? 0x665edba2 : 0x1960a692) : 0;
            if (c.getBackground() instanceof ColorDrawable) {
                int currentColor = ((ColorDrawable) c.getBackground()).getColor();
                ValueAnimator colorAnim = ValueAnimator.ofArgb(currentColor, targetColor);
                colorAnim.setDuration(200);
                colorAnim.addUpdateListener(animator -> 
                    c.setBackgroundColor((int) animator.getAnimatedValue()));
                colorAnim.start();
            } else {
                c.setBackgroundColor(targetColor);
            }
        }
        
        count.setText(n == 0 ? "暂无记录" : n + " 个应用");
        command.setText(fromShelf ? "从桌面移除" : "取消添加");
        
        // Smooth visibility transitions
        if (drag) {
            if (command.getVisibility() != View.VISIBLE) {
                command.setVisibility(View.VISIBLE);
                command.setAlpha(0f);
                command.setTranslationY(d(10));
                command.animate()
                    .alpha(1f)
                    .translationY(0)
                    .setDuration(200)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            }
            
            dock.animate()
                .alpha(0f)
                .setDuration(150)
                .withEndAction(() -> dock.setVisibility(View.INVISIBLE))
                .start();
        } else {
            if (command.getVisibility() == View.VISIBLE) {
                command.animate()
                    .alpha(0f)
                    .translationY(d(10))
                    .setDuration(150)
                    .withEndAction(() -> command.setVisibility(View.GONE))
                    .start();
            }
            
            if (dock.getVisibility() != View.VISIBLE) {
                dock.setVisibility(View.VISIBLE);
                dock.setAlpha(0f);
                dock.animate()
                    .alpha(1f)
                    .setDuration(200)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            }
        }
        
        // Dock targets are resolved separately when the app catalog changes.
    }
    int target(float x,float y){int[] base=new int[2],p=new int[2];root.getLocationOnScreen(base);for(int i=0;i<=8;i++){View v=i==8?command:cells[i];v.getLocationOnScreen(p);float a=x+base[0]-p[0],b=y+base[1]-p[1];if(a>=0&&b>=0&&a<v.getWidth()&&b<v.getHeight())return i;}return -1;}
    boolean handleDrag(DragEvent event){return false;}
    private int launchRevision;

    private Map<String, Long> queryUsage(long begin, long end, Map<String, Long> installed) {
        UsageStatsManager manager = getSystemService(UsageStatsManager.class);
        if (manager == null) return null;
        try {
            UsageEvents events = manager.queryEvents(begin, end);
            if (events == null) return null;
            Map<String, Long> latest = new HashMap<>();
            UsageEvents.Event event = new UsageEvents.Event();
            // ACTIVITY_RESUMED and MOVE_TO_FOREGROUND share the same event value.
            while (events.hasNextEvent() && events.getNextEvent(event)) {
                if (Thread.currentThread().isInterrupted()) return null;
                if (event.getEventType() != UsageEvents.Event.MOVE_TO_FOREGROUND) continue;
                String pkg = event.getPackageName();
                Long installedAt = installed.get(pkg);
                long time = event.getTimeStamp();
                if (installedAt != null && time >= installedAt) {
                    latest.merge(pkg, time, Math::max);
                }
            }
            return latest;
        } catch (SecurityException ex) {
            return null;
        }
    }

    private boolean foreground, catalogDirty = true, snapshotRead, snapshotDirty;
    private Future<?> refreshTask, snapshotTask;
    private ShoreDock.Slot[] dockSlots;
    private final BroadcastReceiver packageChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())
                    && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            reload();
        }
    };

    void reload() {
        catalogDirty = true;
        refresh();
    }

    private void refresh() {
        if (!foreground) return;
        if (refreshTask != null) refreshTask.cancel(true);
        int stamp = ++generation;
        int revision = launchRevision;
        boolean scan = catalogDirty;
        boolean restore = !snapshotRead;
        long end = System.currentTimeMillis();
        long begin = drawerUsage.begin(end);
        Map<String, Long> installed = scan ? new HashMap<>() : drawerUsage.installTimes();
        refreshTask = worker.submit(() -> {
            if (restore) {
                HomeSnapshot cached = HomeSnapshot.read(this);
                runOnUiThread(() -> {
                    if (!foreground || stamp != generation) return;
                    snapshotRead = true;
                    if (cached == null) return;
                    for (Entry entry : cached.recents) index.putIfAbsent(entry.id, entry);
                    dock.bind(cached.dock);
                    render();
                });
            }
            List<Entry> found = new ArrayList<>();
            ShoreDock.Slot[] slots = null;
            if (scan) {
                PackageManager pm = getPackageManager();
                Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                int[] pixelRow = DrawerIcon.newPixelRow();
                for (ResolveInfo info : pm.queryIntentActivities(launcher, 0)) {
                    if (Thread.currentThread().isInterrupted()) return;
                    if (!getPackageName().equals(info.activityInfo.packageName) && info.activityInfo.exported) {
                        String pkg = info.activityInfo.packageName;
                        if (!installed.containsKey(pkg)) {
                            try {
                                installed.put(pkg, pm.getPackageInfo(pkg, 0).firstInstallTime);
                            } catch (PackageManager.NameNotFoundException ex) {
                                continue;
                            }
                        }
                        Entry entry = new Entry(info, pm);
                        entry.drawerIcon = DrawerIcon.normalize(entry.icon, pixelRow);
                        found.add(entry);
                    }
                }
                Collator order = Collator.getInstance();
                found.sort((a, b) -> order.compare(a.name, b.name));
                if (Thread.currentThread().isInterrupted()) return;
                slots = dock.resolve(found);
            }
            if (Thread.currentThread().isInterrupted()) return;
            Map<String, Long> usage = hasUsageAccess() ? queryUsage(begin, end, installed) : null;
            ShoreDock.Slot[] resolved = slots;
            runOnUiThread(() -> {
                if (!foreground || stamp != generation) return;
                List<String> before = new ArrayList<>(recentIds);
                if (scan) {
                    catalogDirty = false;
                    catalog = found;
                    drawerUsage.updateCatalog(installed);
                    drawerOrderDirty = true;
                    index.clear();
                    for (Entry entry : found) index.put(entry.id, entry);
                    recentIds.removeIf(id -> !index.containsKey(id));
                    removeUnavailableLocks();
                    dockSlots = resolved;
                    dock.bind(resolved);
                    loading = false;
                    snapshotDirty = true;
                }
                if (usage != null) {
                    drawerOrderDirty |= drawerUsage.recordEvents(usage, end);
                    if (revision == launchRevision && !usage.isEmpty()) {
                        Map<String, String> launchers = new HashMap<>();
                        for (Entry entry : catalog) launchers.putIfAbsent(packageOf(entry.id), entry.id);
                        for (String id : recentIds) launchers.replace(packageOf(id), id);
                        List<String> used = new ArrayList<>(usage.keySet());
                        used.sort(Comparator.comparingLong(usage::get));
                        for (String pkg : used) {
                            String id = launchers.get(pkg);
                            if (id != null) promoteRecent(id);
                        }
                    }
                }
                if (scan || (!tracking && settle == null)) {
                    List<Entry> beforeOrder = apps;
                    updateDrawerOrder();
                    if (scan && beforeOrder == apps) filter();
                }
                while (recentIds.size() > cells.length) recentIds.removeLast();
                if (!before.equals(recentIds)) saveRecents();
                render();
                writeHomeSnapshot();
            });
        });
    }

    private void writeHomeSnapshot() {
        if (!snapshotDirty || dockSlots == null) return;
        if (snapshotTask != null) snapshotTask.cancel(true);
        List<Entry> entries = new ArrayList<>();
        for (Entry entry : recentSlots()) {
            if (entry != null) entries.add(entry);
        }
        HomeSnapshot snapshot = new HomeSnapshot(entries, dockSlots);
        snapshotDirty = false;
        snapshotTask = worker.submit(() -> {
            if (!snapshot.write(this)) runOnUiThread(() -> snapshotDirty = true);
        });
    }

    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        dock.setForeground(true);
        render();
        refresh();
    }

    @Override protected void onStop() {
        foreground = false;
        generation++;
        dock.setForeground(false);
        library.smoothScrollBy(0, 0);
        if (refreshTask != null) refreshTask.cancel(true);
        if (snapshotTask != null && !snapshotTask.isDone()) {
            snapshotTask.cancel(true);
            snapshotDirty = true;
        }
        if (tracking || settle != null) {
            stopSettle();
            tracking = false;
            finishDrawer(open);
        }
        if (velocity != null) {
            velocity.recycle();
            velocity = null;
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        unregisterReceiver(packageChanges);
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);show(false);}
    @Override public void onBackPressed(){if(open)show(false);else if(!getIntent().hasCategory(Intent.CATEGORY_HOME))super.onBackPressed();}
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            tracking=false; eligible=!drag;
            drawerGestureStartedAtTop=open && !library.canScrollVertically(-1);
            downX=e.getX(); downY=e.getY();
            if(velocity!=null) velocity.recycle();
            velocity=VelocityTracker.obtain();
        }
        if(velocity!=null) velocity.addMovement(e);
        if(action==MotionEvent.ACTION_POINTER_DOWN) eligible=false;
        float dy=e.getY()-downY, dx=e.getX()-downX;
        if(action==MotionEvent.ACTION_MOVE && !tracking && eligible && !drag &&
                Math.abs(dy)>ViewConfiguration.get(this).getScaledTouchSlop()) {
            boolean direction=open ? drawerGestureStartedAtTop && dy>0 : dy<0;
            if(!direction || Math.abs(dx)>Math.abs(dy)*.8f) eligible=false;
            else {
                MotionEvent cancel=MotionEvent.obtain(e); cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel); cancel.recycle();
                stopSettle(); tracking=true; startProgress=progress;
                if (!open && progress == 0f) prepareDrawerOpening();
                drawer.setVisibility(View.VISIBLE); home.setVisibility(View.VISIBLE);
            }
        }
        if(tracking && action==MotionEvent.ACTION_MOVE && eligible) position(startProgress-dy/travel());
        if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL){
            float vy=0;
            if(velocity!=null){velocity.computeCurrentVelocity(1000);vy=velocity.getYVelocity();velocity.recycle();velocity=null;}
            if(tracking){
                tracking=false;
                boolean next=open;
                if(action==MotionEvent.ACTION_UP && eligible){
                    if(Math.abs(vy)>d(550)) next=vy<0;
                    else if(Math.abs(dy)>d(72)) next=dy<0;
                    else next=progress>=.5f;
                }
                settleTo(next,Math.abs(vy));return true;
            }
        }
        return tracking || super.dispatchTouchEvent(e);
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    class Contours extends Drawable {final Paint paint=new Paint(1);final Path path=new Path(); public void draw(Canvas c){c.drawColor(INK);Rect b=getBounds();float w=b.width(),h=b.height();paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(d(1));for(int i=0;i<26;i++){float r=w*(.12f+i*.022f);paint.setColor(i%6==0?0x505b9c88:0x254b8d78);path.reset();for(int j=0;j<=120;j++){double a=j*Math.PI/60,k=1+.13*Math.sin(3*a+i*.023)+.08*Math.cos(5*a-.4);float x=(float)(w*.99+r*k*Math.cos(a)),y=(float)(h*.32+r*k*Math.sin(a)*.85);if(j==0)path.moveTo(x,y);else path.lineTo(x,y);}path.close();c.drawPath(path,paint);}}public void setAlpha(int a){}public void setColorFilter(ColorFilter f){}public int getOpacity(){return PixelFormat.OPAQUE;}}

    private void restoreWallpaper() {
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        String path = prefs.getString("wallpaper_image", null);
        if (path != null) {
            try {
                Bitmap bitmap = BitmapFactory.decodeFile(path);
                if (bitmap != null) {
                    wallpaper.setCustomImage(bitmap);
                }
            } catch (Exception ignored) { }
        }
    }

    private void restoreDefaultWallpaper() {
        // 清除自定义墙纸，恢复默认波浪背景
        getPreferences(MODE_PRIVATE).edit().remove("wallpaper_image").apply();
        wallpaper.clearCustomImage();
        toast("已恢复默认墙纸");
    }

    private void pickWallpaperFromGallery() {
        Intent intent = new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQUEST_WALLPAPER);
        } catch (Exception ex) {
            toast("无法打开相册");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_WALLPAPER && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri == null) return;
            try {
                Bitmap original = MediaStore.Images.Media.getBitmap(getContentResolver(), uri);
                if (original == null) return;
                
                int targetWidth = getResources().getDisplayMetrics().widthPixels;
                int targetHeight = getResources().getDisplayMetrics().heightPixels;
                float scale = Math.max((float)targetWidth / original.getWidth(),
                        (float)targetHeight / original.getHeight());
                int scaledWidth = Math.round(original.getWidth() * scale);
                int scaledHeight = Math.round(original.getHeight() * scale);
                Bitmap scaled = Bitmap.createScaledBitmap(original, scaledWidth, scaledHeight, true);
                if (scaled != original) original.recycle();
                
                int x = (scaledWidth - targetWidth) / 2;
                int y = (scaledHeight - targetHeight) / 2;
                Bitmap cropped = Bitmap.createBitmap(scaled, x, y, targetWidth, targetHeight);
                if (cropped != scaled) scaled.recycle();
                
                java.io.File cacheFile = new java.io.File(getCacheDir(), "wallpaper.png");
                java.io.FileOutputStream out = new java.io.FileOutputStream(cacheFile);
                cropped.compress(Bitmap.CompressFormat.PNG, 100, out);
                out.close();
                
                wallpaper.setCustomImage(cropped);
                getPreferences(MODE_PRIVATE).edit()
                        .putString("wallpaper_image", cacheFile.getAbsolutePath())
                        .apply();
                toast("墙纸已更新");
            } catch (Exception ex) {
                toast("设置墙纸失败");
            }
        }
    }
}
