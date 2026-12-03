package com.example.nativegallery.ui;

import android.app.Activity;
import android.app.Instrumentation;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.ActivityInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Rect;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.WindowManager;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.FrameMetrics;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/** SDK-only runner: independent of Kotlin classes renamed by the target APK's shrinker. */
public final class VideoEditorReleaseInstrumentation extends Instrumentation {
    private Context app;
    private Activity activity;
    private Uri source;
    private String expectedVersion = "0.9.58";
    private boolean checkCollage;
    private final Set<Uri> outputs = new HashSet<>();
    private final Set<Uri> collageMedia = new HashSet<>();
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        if (args != null) {
            expectedVersion = args.getString("expectedVersion", "0.9.58");
            checkCollage = "true".equals(args.getString("collage", "false"));
        }
        start();
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private AccessibilityNodeInfo find(AccessibilityNodeInfo node, String text) {
        if (node == null) return null;
        if (text.contentEquals(node.getText() == null ? "" : node.getText()) ||
                text.contentEquals(node.getContentDescription() == null ? "" : node.getContentDescription())) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = find(node.getChild(i), text);
            if (found != null) return found;
        }
        return null;
    }
    private void click(String text, long timeout) {
        long end = SystemClock.uptimeMillis() + timeout;
        while (SystemClock.uptimeMillis() < end) {
            AccessibilityNodeInfo node = find(getUiAutomation().getRootInActiveWindow(), text);
            if (node == null) for (AccessibilityWindowInfo window : getUiAutomation().getWindows()) {
                node = find(window.getRoot(), text);
                if (node != null) break;
            }
            AccessibilityNodeInfo label = node;
            if (label != null) label.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
            while (node != null) {
                if (node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { SystemClock.sleep(350); return; }
                node = node.getParent();
            }
            if (label != null && label.isVisibleToUser() && label.isEnabled()) {
                Rect bounds = new Rect(); label.getBoundsInScreen(bounds);
                long now = SystemClock.uptimeMillis();
                MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY(), 0);
                MotionEvent up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, bounds.centerX(), bounds.centerY(), 0);
                down.setSource(InputDevice.SOURCE_TOUCHSCREEN); up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                try { getUiAutomation().injectInputEvent(down, true); getUiAutomation().injectInputEvent(up, true); }
                finally { down.recycle(); up.recycle(); }
                SystemClock.sleep(350); return;
            }
            SystemClock.sleep(100);
        }
        StringBuilder visible = new StringBuilder();
        for (AccessibilityWindowInfo window : getUiAutomation().getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            if (root != null) visible.append(' ').append(root.getPackageName());
        }
        throw new AssertionError("Could not activate " + text + "; visible window packages:" + visible);
    }
    private Set<Uri> exports() {
        Set<Uri> result = new HashSet<>();
        try (Cursor cursor = app.getContentResolver().query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Video.Media._ID}, "_display_name LIKE ? AND is_pending=0", new String[]{"PhotoLane_Edit_%"}, null)) {
            if (cursor != null) while (cursor.moveToNext()) result.add(ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0)));
        }
        return result;
    }
    private byte[] hash(Uri uri) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = app.getContentResolver().openInputStream(uri)) {
            byte[] bytes = new byte[16384]; int count;
            while ((count = input.read(bytes)) != -1) digest.update(bytes, 0, count);
        }
        return digest.digest();
    }
    private Set<Uri> collageExports() {
        Set<Uri> result = new HashSet<>();
        try (Cursor cursor = app.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[]{"_id"}, "_display_name LIKE ? AND is_pending=0", new String[]{"Collage_%"}, null)) {
            if (cursor != null) while (cursor.moveToNext()) result.add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0)));
        }
        return result;
    }
    private void setSlider(String label, float value) {
        long deadline = SystemClock.uptimeMillis() + 8000;
        float maximum = label.equals("Gap") ? 18f : 24f;
        while (SystemClock.uptimeMillis() < deadline) {
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            AccessibilityNodeInfo node = find(root, label + " slider");
            if (node == null || node.getRangeInfo() == null) node = findRange(root, maximum);
            if (node != null) {
                AccessibilityNodeInfo.RangeInfo range = node.getRangeInfo();
                float desired = range == null ? value : range.getMin() + (range.getMax()-range.getMin()) * value / maximum;
                float tolerance = range == null ? .6f : (range.getMax()-range.getMin()) * .6f / maximum;
                Bundle arguments = new Bundle(); arguments.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, desired);
                if (node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), arguments)) {
                    SystemClock.sleep(350); node.refresh();
                    if (node.getRangeInfo()!=null && Math.abs(node.getRangeInfo().getCurrent()-desired)<tolerance) return;
                }
                // OEM bridges may expose a slider range without ACTION_SET_PROGRESS.
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
                SystemClock.sleep(200); node.refresh();
                Rect bounds = new Rect(); node.getBoundsInScreen(bounds);
                float inset = 11f * app.getResources().getDisplayMetrics().density;
                float x = bounds.left + inset + Math.max(1f,bounds.width()-2f*inset) * value / maximum;
                long now = SystemClock.uptimeMillis();
                MotionEvent down = MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,x,bounds.exactCenterY(),0);
                MotionEvent up = MotionEvent.obtain(now,now+70,MotionEvent.ACTION_UP,x,bounds.exactCenterY(),0);
                down.setSource(InputDevice.SOURCE_TOUCHSCREEN); up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                try { getUiAutomation().injectInputEvent(down,true); getUiAutomation().injectInputEvent(up,true); }
                finally { down.recycle(); up.recycle(); }
                SystemClock.sleep(350);
                node.refresh();
                if (node.getRangeInfo()!=null && Math.abs(node.getRangeInfo().getCurrent()-desired)<tolerance) return;
            }
            SystemClock.sleep(100);
        }
        AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
        StringBuilder ranges = new StringBuilder(); appendRangeInfo(root,ranges);
        throw new AssertionError("Could not adjust " + label + "; window=" + (root == null ? "none" : root.getPackageName()) + "; ranges=" + ranges);
    }
    private AccessibilityNodeInfo findRange(AccessibilityNodeInfo node,float maximum) {
        if (node == null) return null;
        AccessibilityNodeInfo.RangeInfo range = node.getRangeInfo();
        if (range != null && Math.abs(range.getMax()-maximum)<.01f && node.isVisibleToUser()) return node;
        for (int i=0;i<node.getChildCount();i++) {
            AccessibilityNodeInfo found = findRange(node.getChild(i),maximum);
            if (found != null) return found;
        }
        return null;
    }
    private void appendRangeInfo(AccessibilityNodeInfo node,StringBuilder output) {
        if (node == null || output.length()>600) return;
        AccessibilityNodeInfo.RangeInfo range=node.getRangeInfo();
        if (range != null) output.append('[').append(range.getMin()).append("..").append(range.getMax()).append(" current=")
                .append(range.getCurrent()).append(" visible=").append(node.isVisibleToUser()).append(']');
        for (int i=0;i<node.getChildCount();i++) appendRangeInfo(node.getChild(i),output);
    }
    private String verifyCollage(SharedPreferences prefs) throws Exception {
        Map<Uri, byte[]> originals = new LinkedHashMap<>();
        String[] names = new String[4];
        int[] colours = new int[]{Color.rgb(70,140,175), Color.rgb(115,140,145), Color.rgb(160,140,115), Color.rgb(205,140,85)};
        Set<Uri> existing = collageExports();
        for (int i = 0; i < 4; i++) {
            names[i] = "PhotoLaneCollageOptimized_" + System.nanoTime() + ".jpg";
            ContentValues values = new ContentValues();
            values.put("_display_name", names[i]); values.put("mime_type", "image/jpeg"); values.put("is_pending", 1);
            values.put("relative_path", "Pictures/Photo Lane Test Fixtures"); values.put("datetaken", System.currentTimeMillis());
            Uri uri = app.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            check(uri != null, "Could not create collage fixture"); collageMedia.add(uri);
            Bitmap bitmap = Bitmap.createBitmap(240,320,Bitmap.Config.ARGB_8888); bitmap.eraseColor(colours[i]);
            try (OutputStream output = app.getContentResolver().openOutputStream(uri)) { check(bitmap.compress(Bitmap.CompressFormat.JPEG,96,output), "Fixture encoding failed"); }
            finally { bitmap.recycle(); }
            values.clear(); values.put("is_pending",0); app.getContentResolver().update(uri,values,null,null);
            originals.put(uri,hash(uri));
        }
        runOnMainSync(() -> activity.finish()); waitForIdleSync(); prefs.edit().clear().commit();
        activity = startActivitySync(app.getPackageManager().getLaunchIntentForPackage(app.getPackageName()));
        runOnMainSync(() -> activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
        click("Menu",15000); click("Collage studio",15000);
        for (String name : names) click(name,15000);
        click("Create collage",5000);
        int orientation = activity.getRequestedOrientation();
        HandlerThread metricsThread = new HandlerThread("collage-qa-frames"); metricsThread.start();
        CopyOnWriteArrayList<Double> frames = new CopyOnWriteArrayList<>();
        android.view.Window.OnFrameMetricsAvailableListener frameListener = (window, metrics, dropped) ->
                frames.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1000000.0);
        boolean recordingFrames = false;
        try {
            runOnMainSync(() -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
            SystemClock.sleep(700);
            runOnMainSync(() -> activity.getWindow().addOnFrameMetricsAvailableListener(frameListener,new Handler(metricsThread.getLooper())));
            recordingFrames = true;
            click("Layouts",5000); click("Layout Grid",5000); click("4:3",5000);
            click("Style",5000); click("Backdrop Cream",5000); setSlider("Gap",12f); setSlider("Corners",20f);
            click("Fit full photos",5000); click("Photos",5000); click("1600 px",5000);
            click("Save collage · 1600 px",8000);
            long deadline = SystemClock.uptimeMillis() + 45000;
            Set<Uri> added = new HashSet<>();
            while (SystemClock.uptimeMillis() < deadline) {
                added = collageExports(); added.removeAll(existing);
                if (!added.isEmpty()) break; SystemClock.sleep(150);
            }
            collageMedia.addAll(added); check(added.size()==1,"Expected one new collage copy");
            Bitmap result;
            try (InputStream input = app.getContentResolver().openInputStream(added.iterator().next())) { result = BitmapFactory.decodeStream(input); }
            check(result != null,"Collage must decode");
            try {
                check(result.getWidth()==1600 && result.getHeight()==1200,"Collage output format/size must match controls");
                int border=result.getPixel(0,0);
                check(Math.abs(Color.red(border)-245)<8 && Math.abs(Color.green(border)-239)<8 && Math.abs(Color.blue(border)-230)<8,"Cream backdrop must reach exported pixels");
                for (int wanted : colours) {
                    int matches=0;
                    for (int y=20;y<result.getHeight();y+=20) for (int x=20;x<result.getWidth();x+=20) {
                        int c=result.getPixel(x,y);
                        if(Math.abs(Color.red(c)-Color.red(wanted))<10 && Math.abs(Color.green(c)-Color.green(wanted))<10 && Math.abs(Color.blue(c)-Color.blue(wanted))<10) matches++;
                    }
                    check(matches>8,"Each chosen photo must appear in the collage");
                }
                for (Map.Entry<Uri,byte[]> original : originals.entrySet()) check(Arrays.equals(original.getValue(),hash(original.getKey())),"Collage original changed");
                ArrayList<Double> sorted = new ArrayList<>(frames); Collections.sort(sorted);
                check(sorted.size()>20,"Actual collage frames must be measured");
                double p95 = sorted.get((int)((sorted.size()-1)*.95));
                return "OK (optimized Collage Studio in landscape): 1600x1200; four photos, style sliders, fit mode and background verified; originals unchanged; frames=" + sorted.size() + ", p95Ms=" + p95 + "\n";
            } finally { result.recycle(); }
        } finally {
            if (recordingFrames) runOnMainSync(() -> activity.getWindow().removeOnFrameMetricsAvailableListener(frameListener));
            metricsThread.quitSafely();
            runOnMainSync(() -> activity.setRequestedOrientation(orientation));
        }
    }
    @Override public void onStart() {
        app = getTargetContext();
        SharedPreferences prefs = app.getSharedPreferences("photo_lane_navigation", Context.MODE_PRIVATE);
        Map<String, ?> saved = prefs.getAll();
        Bundle report = new Bundle();
        int result = Activity.RESULT_CANCELED;
        try {
            AccessibilityServiceInfo service = getUiAutomation().getServiceInfo();
            service.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
            getUiAutomation().setServiceInfo(service);
            try (InputStream command = new android.os.ParcelFileDescriptor.AutoCloseInputStream(
                    getUiAutomation().executeShellCommand("cmd statusbar collapse"))) {
                while (command.read() != -1) { /* Wait for the panel to close before launching. */ }
            }
            check((app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0, "Use the optimized APK");
            check(expectedVersion.equals(app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName), "Wrong app version");
            prefs.edit().clear().commit();
            String title = "PhotoLaneOptimizedCheck_" + System.nanoTime() + ".mp4";
            ContentValues values = new ContentValues();
            values.put("_display_name", title); values.put("mime_type", "video/mp4");
            values.put("relative_path", "Movies/Photo Lane Test Fixtures"); values.put("datetaken", System.currentTimeMillis()); values.put("is_pending", 1);
            source = app.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
            check(source != null, "Could not create generated fixture");
            try (InputStream input = getContext().getAssets().open("video-editor-fixture.mp4"); OutputStream output = app.getContentResolver().openOutputStream(source)) {
                byte[] bytes = new byte[16384]; int count;
                while ((count = input.read(bytes)) != -1) output.write(bytes, 0, count);
            }
            values.clear(); values.put("is_pending", 0); app.getContentResolver().update(source, values, null, null);
            byte[] original = hash(source); Set<Uri> existing = exports();
            activity = startActivitySync(app.getPackageManager().getLaunchIntentForPackage(app.getPackageName()));
            runOnMainSync(() -> activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            click("Photos", 15000); click(title, 25000); click("Edit video", 15000);
            click("Crop", 15000); click("1:1", 5000); click("Filters", 5000); click("Mono", 5000);
            click("Export", 15000); click("Save video", 5000);
            long deadline = SystemClock.uptimeMillis() + 90000;
            while (SystemClock.uptimeMillis() < deadline) {
                Set<Uri> added = exports(); added.removeAll(existing); outputs.addAll(added);
                if (!outputs.isEmpty()) break; SystemClock.sleep(150);
            }
            check(outputs.size() == 1, "Expected one published edited copy");
            MediaMetadataRetriever reader = new MediaMetadataRetriever();
            try {
                reader.setDataSource(app, outputs.iterator().next());
                long duration = Long.parseLong(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                Bitmap image = reader.getFrameAtTime(1000000, MediaMetadataRetriever.OPTION_CLOSEST);
                check(image != null, "Export must decode");
                try {
                    check(image.getWidth() == image.getHeight(), "Crop must reach exported pixels");
                    check(duration >= 5800 && duration <= 6300, "Export duration must match the source");
                    long colour = 0; int count = 0;
                    for (int y = 10; y < image.getHeight(); y += 12) for (int x = 10; x < image.getWidth(); x += 12) {
                        int c = image.getPixel(x,y); colour += Math.abs(Color.red(c)-Color.green(c)) + Math.abs(Color.red(c)-Color.blue(c)); count++;
                    }
                    check((double) colour / count < 8, "Mono filter must reach exported pixels");
                    check(Arrays.equals(original, hash(source)), "Original media must remain unchanged");
                    report.putString("stream", "OK (optimized crop/filter/export): " + image.getWidth() + "x" + image.getHeight() + ", " + duration + " ms; original unchanged\n");
                    result = Activity.RESULT_OK;
                } finally { image.recycle(); }
            } finally { reader.release(); }
            if (checkCollage) report.putString("stream", report.getString("stream", "") + verifyCollage(prefs));
        } catch (Throwable failure) {
            result = Activity.RESULT_CANCELED;
            StringWriter trace = new StringWriter(); failure.printStackTrace(new PrintWriter(trace)); report.putString("stream", trace.toString());
        } finally {
            if (activity != null) runOnMainSync(() -> activity.finish());
            waitForIdleSync();
            for (Uri uri : outputs) app.getContentResolver().delete(uri, null, null);
            for (Uri uri : collageMedia) app.getContentResolver().delete(uri, null, null);
            if (source != null) app.getContentResolver().delete(source, null, null);
            SharedPreferences.Editor editor = prefs.edit().clear();
            for (Map.Entry<String, ?> entry : saved.entrySet()) {
                String key = entry.getKey(); Object value = entry.getValue();
                if (value instanceof String) editor.putString(key, (String)value);
                else if (value instanceof Integer) editor.putInt(key, (Integer)value);
                else if (value instanceof Long) editor.putLong(key, (Long)value);
                else if (value instanceof Float) editor.putFloat(key, (Float)value);
                else if (value instanceof Boolean) editor.putBoolean(key, (Boolean)value);
                else if (value instanceof Set) editor.putStringSet(key, (Set<String>)value);
            }
            editor.commit(); finish(result, report);
        }
    }
}
