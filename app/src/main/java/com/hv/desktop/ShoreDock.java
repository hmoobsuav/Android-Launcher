package com.hv.desktop;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.provider.Telephony;
import android.telecom.TelecomManager;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;

final class ShoreDock extends LinearLayout {
    private static final String[] TITLES = {"电话", "短信", "相机", "浏览器"};
    private static final String[][] NAMES = {{"电话","拨号","phone","dialer"},{"短信","信息","messages","messaging","sms"},{"相机","照相机","camera"},{"浏览器","browser","chrome","firefox","edge","brave"}};
    private static final String[][] TOKENS = {{"dialer","incallui","phone"},{"messaging","mms","messages","sms"},{"camera","snapcam"},{"browser","chrome","firefox","sbrowser","emmx","brave"}};
    private static final int[] FALLBACK = {android.R.drawable.ic_menu_call, android.R.drawable.ic_dialog_email, android.R.drawable.ic_menu_camera, android.R.drawable.ic_menu_compass};
    private final ShoreActivity host;
    private final Intent[] targets = new Intent[4];
    private final ImageView[] icons = new ImageView[4];
    private final View arrow;
    private final ValueAnimator nudge;
    private final Runnable playNudge = this::playNudge;
    private float drawerProgress;
    private boolean visible, foreground;
    private float arrowOffset;

    ShoreDock(ShoreActivity activity) {
        super(activity);
        host = activity;
        setGravity(Gravity.CENTER_VERTICAL);
        arrow = new View(host) {
            final android.graphics.Paint pen = new android.graphics.Paint(1);
            @Override protected void onDraw(android.graphics.Canvas c) {
                float u = host.getResources().getDisplayMetrics().density;
                c.save(); c.translate(getWidth()/2f,getHeight()/2f); c.scale(u,u);
                pen.setColor(0xff24473e); c.drawCircle(0,0,19,pen);
                c.translate(0, arrowOffset);
                pen.setStrokeWidth(2.25f); pen.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                for(int i=0;i<2;i++){float y=-5+i*6;pen.setColor(i==0?ShoreActivity.MINT:0xff74a690);c.drawLine(-6,y+5,0,y,pen);c.drawLine(0,y,6,y+5,pen);} c.restore();
            }
        };
        arrow.setContentDescription("全部应用，上滑或点按打开");
        arrow.setOnClickListener(v -> host.show(true));
        arrow.setFocusable(true);
        for (int i = 0; i < 4; i++) {
            if (i == 2) addView(arrow, host.d(48), -1);
            final int slot = i;
            FrameLayout hit = new FrameLayout(host);
            hit.setContentDescription(TITLES[i]);
            hit.setFocusable(true);
            hit.setOnClickListener(v -> launch(slot));
            hit.setOnLongClickListener(v -> {
                Intent target = targets[slot];
                if (target == null) return false;
                ComponentName component = target.getComponent();
                String pkg = component == null ? target.getPackage() : component.getPackageName();
                return host.showAppMenu(v, pkg, component == null ? null : component.flattenToString());
            });
            ImageView image = new ImageView(host);
            icons[i] = image;
            hit.addView(image, new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
            hit.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or,ob) -> {
                int side=Math.min(host.d(64),Math.min(b-t,Math.round((r-l)*.82f)));
                int x=Math.max(0,(r-l-side)/2), y=Math.max(0,(b-t-side)/2);
                image.setPadding(x,y,x,y);
            });
            addView(hit, new LinearLayout.LayoutParams(0,-1,1));
        }
        nudge = ValueAnimator.ofFloat(0f, -6f, 0f);
        nudge.setDuration(850);
        nudge.addUpdateListener(animation -> {
            arrowOffset = (float) animation.getAnimatedValue();
            arrow.invalidate();
        });
        nudge.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (canNudge()) postDelayed(playNudge, 2400);
            }
        });
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        this.visible = visible;
        if (nudge != null) updateNudge();
    }

    void setDrawerProgress(float progress) {
        boolean wasClosed = drawerProgress == 0f;
        drawerProgress = progress;
        if (wasClosed != (progress == 0f)) updateNudge();
    }

    void setForeground(boolean foreground) {
        this.foreground = foreground;
        updateNudge();
    }

    private boolean canNudge() {
        return visible && foreground && drawerProgress == 0f
                && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled());
    }

    private void playNudge() {
        if (canNudge()) nudge.start();
    }

    private void updateNudge() {
        removeCallbacks(playNudge);
        if (canNudge()) {
            if (!nudge.isStarted()) postDelayed(playNudge, 450);
        } else {
            nudge.cancel();
            if (arrowOffset != 0f) {
                arrowOffset = 0f;
                arrow.invalidate();
            }
        }
    }

    private Intent probe(int i) {
        switch (i) {
            case 0: return new Intent(Intent.ACTION_DIAL, Uri.parse("tel:"));
            case 1: return new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"));
            case 2: return new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
            default: return new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid/")).addCategory(Intent.CATEGORY_BROWSABLE);
        }
    }

    private String preferred(int i) {
        if (i == 0) {
            TelecomManager tm = host.getSystemService(TelecomManager.class);
            if (tm != null && tm.getDefaultDialerPackage() != null) return tm.getDefaultDialerPackage();
        }
        if (i == 1) {
            String sms = Telephony.Sms.getDefaultSmsPackage(host);
            if (sms != null) return sms;
        }
        ResolveInfo match = host.getPackageManager().resolveActivity(probe(i), PackageManager.MATCH_DEFAULT_ONLY);
        if (match == null || match.activityInfo == null || "android".equals(match.activityInfo.packageName)) return null;
        return match.activityInfo.packageName;
    }

    static final class Slot {
        final Intent intent;
        final Drawable icon;

        Slot(Intent intent, Drawable icon) {
            this.intent = intent;
            this.icon = icon;
        }
    }

    Slot[] resolve(List<ShoreActivity.Entry> apps) {
        Slot[] slots = new Slot[targets.length];
        PackageManager pm = host.getPackageManager();
        for (int i=0; i<4; i++) {
            String pkg = null;
            try { pkg = preferred(i); } catch (SecurityException ignored) { }
            List<ResolveInfo> handlers = pm.queryIntentActivities(probe(i), PackageManager.MATCH_DEFAULT_ONLY);
            int best = 0;
            ShoreActivity.Entry winner = null;
            for (ShoreActivity.Entry e : apps) {
                String name = e.name.trim().toLowerCase(Locale.ROOT);
                String p = ComponentName.unflattenFromString(e.id).getPackageName();
                int rank = 0;
                for (String token : TOKENS[i]) if (p.toLowerCase(Locale.ROOT).matches(".*[.]"+token+"([.].*)?")) rank = 10;
                for (String n : NAMES[i]) if (name.equals(n)) rank += 20;
                for (ResolveInfo r : handlers) if (p.equals(r.activityInfo.packageName)) { rank += 100; break; }
                if (p.equals(pkg)) rank += 1000;
                if (rank > best) { best = rank; winner = e; }
            }
            Intent action = i == 3 ? Intent.makeMainSelectorActivity(Intent.ACTION_MAIN,Intent.CATEGORY_APP_BROWSER) : probe(i);
            Drawable icon = null;
            if (pkg != null && (winner == null || best < 1000)) {
                Intent main = pm.getLaunchIntentForPackage(pkg);
                if (main != null) action = main;
                else if (i != 3) action.setPackage(pkg);
                try { icon = pm.getApplicationIcon(pkg); } catch (PackageManager.NameNotFoundException ignored) { }
            } else if (winner != null) {
                action = Intent.makeMainActivity(ComponentName.unflattenFromString(winner.id));
                Drawable.ConstantState cs = winner.icon.getConstantState();
                icon = cs == null ? winner.icon : cs.newDrawable(getResources());
            }
            slots[i] = new Slot(action, icon);
        }
        return slots;
    }

    void bind(Slot[] slots) {
        for (int i = 0; i < targets.length; i++) {
            Slot slot = slots == null ? null : slots[i];
            targets[i] = slot == null ? (i == 3 ? Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER) : probe(i)) : slot.intent;
            if (slot == null || slot.icon == null) icons[i].setImageResource(FALLBACK[i]);
            else icons[i].setImageDrawable(slot.icon);
        }
    }

    private void launch(int slot) {
        Intent target = new Intent(targets[slot]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (target.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            target.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        }
        try {
            host.startActivity(target);
            ComponentName component = target.getComponent();
            host.recordDrawerLaunch(component == null ? target.getPackage() : component.getPackageName());
        } catch (android.content.ActivityNotFoundException | SecurityException ex) {
            host.toast("没有可打开的" + TITLES[slot] + "应用");
        }
    }
}
