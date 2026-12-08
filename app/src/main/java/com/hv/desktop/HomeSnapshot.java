package com.hv.desktop;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.AtomicFile;
import java.io.*;
import java.util.ArrayList;
import java.util.List;

final class HomeSnapshot {
    private static final int VERSION = 1;
    private static final int DOCK_SIZE = 4;
    private static final int ICON_SIZE = 96;
    final List<ShoreActivity.Entry> recents;
    final ShoreDock.Slot[] dock;

    HomeSnapshot(List<ShoreActivity.Entry> recents, ShoreDock.Slot[] dock) {
        this.recents = recents;
        this.dock = dock;
    }

    private static AtomicFile file(Context context) {
        return new AtomicFile(new File(context.getCacheDir(), "home-snapshot"));
    }

    static HomeSnapshot read(Context context) {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(file(context).openRead()))) {
            if (in.readInt() != VERSION) return null;
            int count = in.readInt();
            if (count < 0 || count > 8) return null;
            List<ShoreActivity.Entry> recents = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                recents.add(new ShoreActivity.Entry(in.readUTF(), in.readUTF(), readIcon(context, in)));
            }
            ShoreDock.Slot[] dock = new ShoreDock.Slot[DOCK_SIZE];
            for (int i = 0; i < DOCK_SIZE; i++) {
                String uri = in.readUTF();
                Drawable icon = readIcon(context, in);
                if (!uri.isEmpty()) dock[i] = new ShoreDock.Slot(Intent.parseUri(uri, Intent.URI_INTENT_SCHEME), icon);
            }
            return new HomeSnapshot(recents, dock);
        } catch (IOException | java.net.URISyntaxException | RuntimeException ex) {
            return null;
        }
    }

    private static Drawable readIcon(Context context, DataInputStream in) throws IOException {
        int size = in.readInt();
        if (size == 0) return null;
        if (size < 0 || size > 64 * 1024) throw new IOException("Invalid icon size");
        byte[] data = new byte[size];
        in.readFully(data);
        Bitmap image = BitmapFactory.decodeByteArray(data, 0, size);
        return image == null ? null : new BitmapDrawable(context.getResources(), image);
    }

    boolean write(Context context) {
        AtomicFile file = file(context);
        FileOutputStream stream = null;
        try {
            stream = file.startWrite();
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(stream));
            out.writeInt(VERSION);
            out.writeInt(recents.size());
            for (ShoreActivity.Entry entry : recents) {
                out.writeUTF(entry.id);
                out.writeUTF(entry.name);
                writeIcon(out, entry.icon);
            }
            for (int i = 0; i < DOCK_SIZE; i++) {
                ShoreDock.Slot slot = dock == null ? null : dock[i];
                out.writeUTF(slot == null ? "" : slot.intent.toUri(Intent.URI_INTENT_SCHEME));
                writeIcon(out, slot == null ? null : slot.icon);
            }
            out.flush();
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            file.finishWrite(stream);
            return true;
        } catch (IOException | RuntimeException ex) {
            if (stream != null) file.failWrite(stream);
            return false;
        }
    }

    private static void writeIcon(DataOutputStream out, Drawable icon) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        if (icon == null || icon.getConstantState() == null) {
            out.writeInt(0);
            return;
        }
        Drawable copy = icon.getConstantState().newDrawable().mutate();
        Bitmap image = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888);
        int width = Math.max(1, copy.getIntrinsicWidth());
        int height = Math.max(1, copy.getIntrinsicHeight());
        float scale = (float) ICON_SIZE / Math.max(width, height);
        int w = Math.max(1, Math.round(width * scale));
        int h = Math.max(1, Math.round(height * scale));
        int x = (ICON_SIZE - w) / 2, y = (ICON_SIZE - h) / 2;
        copy.setBounds(new Rect(x, y, x + w, y + h));
        copy.draw(new Canvas(image));
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        image.compress(Bitmap.CompressFormat.PNG, 100, png);
        image.recycle();
        out.writeInt(png.size());
        png.writeTo(out);
    }
}