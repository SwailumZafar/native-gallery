package com.example.nativegallery.ui;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.FrameMetrics;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLongArray;

/** Real launch frames and a warm Recents return, without any dependency on target Kotlin names. */
public final class GalleryLaunchReleaseInstrumentation extends Instrumentation {
    private String version;
    private String inspectAlbum;
    private String inspectTitle;
    private boolean capture=true;
    private boolean direct;
    private Activity activity;
    private final CopyOnWriteArrayList<Double> frames = new CopyOnWriteArrayList<>();
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        version = args.getString("expectedVersion", "0.9.60");
        inspectAlbum = args.getString("inspectAlbum", "");
        inspectTitle = args.getString("inspectTitle", "");
        capture = !"false".equals(args.getString("capture", "true"));
        direct = "true".equals(args.getString("directLaunch"));
        start();
    }
    private static void check(boolean valid, String message) { if (!valid) throw new AssertionError(message); }
    private AccessibilityNodeInfo find(AccessibilityNodeInfo node, String value) {
        return find(node,value,false);
    }
    private AccessibilityNodeInfo find(AccessibilityNodeInfo node, String value, boolean descriptionOnly) {
        if (node == null) return null;
        if ((!descriptionOnly && value.contentEquals(node.getText()==null?"":node.getText())) ||
            value.contentEquals(node.getContentDescription()==null?"":node.getContentDescription())) return node;
        for(int i=0;i<node.getChildCount();i++) { AccessibilityNodeInfo found=find(node.getChild(i),value,descriptionOnly);if(found!=null)return found; }
        return null;
    }
    private AccessibilityNodeInfo waitFor(String value) {
        return waitFor(value,false);
    }
    private AccessibilityNodeInfo waitFor(String value, boolean descriptionOnly) {
        long deadline=SystemClock.uptimeMillis()+20000;
        while(SystemClock.uptimeMillis()<deadline) {
            AccessibilityNodeInfo node=find(getUiAutomation().getRootInActiveWindow(),value,descriptionOnly);
            if(node!=null)return node;
            SystemClock.sleep(80);
        }
        throw new AssertionError("Gallery did not show "+value+"; check the phone for App Lock");
    }
    private void click(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo target=node;
        target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
        SystemClock.sleep(100);target.refresh();
        Rect visibleBounds=new Rect();target.getBoundsInScreen(visibleBounds);
        int height=getTargetContext().getResources().getDisplayMetrics().heightPixels;
        float chrome=100*getTargetContext().getResources().getDisplayMetrics().density;
        for(int i=0;i<3 && visibleBounds.centerY()>height-chrome;i++) {
            AccessibilityNodeInfo scroller=target.getParent();
            while(scroller!=null && !scroller.isScrollable())scroller=scroller.getParent();
            check(scroller!=null && scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD),"Cannot bring card above navigation");
            SystemClock.sleep(500);target.refresh();target.getBoundsInScreen(visibleBounds);
        }
        while(node!=null) {
            if(node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK))return;
            node=node.getParent();
        }
        // Some OEM bridges expose the card image without its custom Compose click action.
        Rect bounds=new Rect();target.getBoundsInScreen(bounds);
        check(target.isVisibleToUser() && bounds.width()>0 && bounds.height()>0,"No visible tap target");
        long now=SystemClock.uptimeMillis();
        MotionEvent down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,bounds.exactCenterX(),bounds.exactCenterY(),0);
        MotionEvent up=MotionEvent.obtain(now,now+50,MotionEvent.ACTION_UP,bounds.exactCenterX(),bounds.exactCenterY(),0);
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {check(getUiAutomation().injectInputEvent(down,true) && getUiAutomation().injectInputEvent(up,true),"Tap injection failed");}
        finally {down.recycle();up.recycle();}
    }
    private void screenshot(File folder,String name) throws Exception {
        Bitmap bitmap=getUiAutomation().takeScreenshot();
        check(bitmap!=null,"No physical display capture");
        try(FileOutputStream stream=new FileOutputStream(new File(folder,name+".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG,100,stream);
        } finally {bitmap.recycle();}
    }
    private AccessibilityNodeInfo editable(AccessibilityNodeInfo node) {
        return editable(node,null);
    }
    private AccessibilityNodeInfo editable(AccessibilityNodeInfo node,String value) {
        if(node==null)return null;
        Rect bounds=new Rect();node.getBoundsInScreen(bounds);
        int width=getTargetContext().getResources().getDisplayMetrics().widthPixels;
        int height=getTargetContext().getResources().getDisplayMetrics().heightPixels;
        // Retained pager pages can report visible=true even with negative screen bounds.
        if(node.isEditable() && node.isVisibleToUser() && bounds.left>=0 && bounds.top>=0 &&
            bounds.right<=width && bounds.bottom<=height && bounds.width()>0 &&
            (value==null || value.contentEquals(node.getText()==null?"":node.getText())))return node;
        for(int i=0;i<node.getChildCount();i++) { AccessibilityNodeInfo n=editable(node.getChild(i),value);if(n!=null)return n; }
        return null;
    }
    @Override public void onStart() {
        Bundle report=new Bundle();int result=Activity.RESULT_CANCELED;
        HandlerThread metricsThread=new HandlerThread("LaunchFrameCheck");metricsThread.start();
        android.view.Window.OnFrameMetricsAvailableListener listener=(window,metrics,dropped)->
            frames.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION)/1000000.0);
        try {
            Context app=getTargetContext();
            check(version.equals(app.getPackageManager().getPackageInfo(app.getPackageName(),0).versionName),"Wrong installed app version");
            if (direct) {
                // Opt-in smoke test. Restore even an absent preference immediately
                // after onCreate reads it, before waiting for any UI assertions.
                android.content.SharedPreferences settings =
                    app.getSharedPreferences("native_gallery_settings", Context.MODE_PRIVATE);
                String key = "show_launch_intro";
                boolean existed = settings.contains(key);
                boolean previous = settings.getBoolean(key, true);
                Intent launch = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
                try {
                    if (previous) check(settings.edit().putBoolean(key, false).commit(), "Cannot set direct launch");
                    activity = startActivitySync(launch);
                } finally {
                    if (previous) {
                        android.content.SharedPreferences.Editor edit = settings.edit();
                        check((existed ? edit.putBoolean(key, true) : edit.remove(key)).commit(), "Cannot restore intro preference");
                    }
                }
                check(settings.contains(key) == existed && settings.getBoolean(key, true) == previous,
                    "Intro preference changed");
                runOnMainSync(() -> activity.getWindow().addOnFrameMetricsAvailableListener(listener, new Handler(metricsThread.getLooper())));
                SystemClock.sleep(400);
                int id = app.getResources().getIdentifier("photo_lane_intro_timing", "id", app.getPackageName());
                Object[] tag = new Object[1];
                runOnMainSync(() -> tag[0] = activity.getWindow().getDecorView().getTag(id));
                check(tag[0] == null, "Direct launch replayed the wordmark");
                int count = frames.size();
                waitFor("Search albums");
                report.putString("stream", "OK (direct launch) Albums visible, preference restored, windowFrames=" + count + "\n");
                result = Activity.RESULT_OK;
                return;
            }
            File folder=new File(app.getExternalFilesDir(null),"launch-verification");check(folder.isDirectory()||folder.mkdirs(),"No evidence directory");
            if(capture)getUiAutomation(); // Connect before launch, never midway through the lettering.
            Intent launch=app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
            activity=startActivitySync(launch);
            runOnMainSync(()->activity.getWindow().addOnFrameMetricsAvailableListener(listener,new Handler(metricsThread.getLooper())));
            if(capture) for(int i=0;i<9;i++) { screenshot(folder,"launch-"+i);SystemClock.sleep(90); }
            if(!capture) {
                // Accessibility connection/traversal itself can stall a first composition.
                // Read only the renderer's atomic completion flag until motion has finished.
                int key=app.getResources().getIdentifier("photo_lane_intro_timing","id",app.getPackageName());
                Object[] value=new Object[1];long end=SystemClock.uptimeMillis()+15000;
                do {
                    runOnMainSync(()->value[0]=activity.getWindow().getDecorView().getTag(key));
                    if(value[0] instanceof AtomicLongArray)break;
                    SystemClock.sleep(20);
                } while(SystemClock.uptimeMillis()<end);
                check(value[0] instanceof AtomicLongArray,"Intro surface was not attached");
                while(((AtomicLongArray)value[0]).get(1)!=1 && SystemClock.uptimeMillis()<end)SystemClock.sleep(16);
            }
            long deadline=SystemClock.uptimeMillis()+15000;
            while(find(getUiAutomation().getRootInActiveWindow(),"Photo Lane")!=null && SystemClock.uptimeMillis()<deadline)SystemClock.sleep(80);
            waitFor("Search albums");
            if(!inspectAlbum.isEmpty()) {
                click(waitFor(inspectAlbum,true));
                if(capture) for(int i=0;i<8;i++) { screenshot(folder,"album-"+i);SystemClock.sleep(70); }
                if(!inspectTitle.isEmpty())waitFor(inspectTitle);
                runOnMainSync(()->activity.moveTaskToBack(true));SystemClock.sleep(1500);
                app.startActivity(new Intent(launch).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));
                if(!inspectTitle.isEmpty())waitFor(inspectTitle);
                check(find(getUiAutomation().getRootInActiveWindow(),"Photo Lane")==null,"Warm task replayed the intro");
                if(capture) screenshot(folder,"warm-album");
                click(waitFor("Back"));
                if(capture) for(int i=0;i<6;i++) { screenshot(folder,"return-"+i);SystemClock.sleep(60); }
                waitFor(inspectAlbum,true);
            }
            ArrayList<Double> sorted=new ArrayList<>(frames);Collections.sort(sorted);
            int timingId=app.getResources().getIdentifier("photo_lane_intro_timing","id",app.getPackageName());
            Object[] tag=new Object[1];runOnMainSync(()->tag[0]=activity.getWindow().getDecorView().getTag(timingId));
            check(tag[0] instanceof AtomicLongArray,"Independent intro timing was not recorded");
            AtomicLongArray intro=(AtomicLongArray)tag[0];
            check(intro.get(0)>20 && intro.get(1)==1,"Intro did not complete and present enough real frames");
            ArrayList<Double> gaps=new ArrayList<>();
            for(int i=0;i<Math.min(512,intro.get(0)-1);i++) gaps.add(intro.get(i+2)/1000000.0);
            double elapsed=0,maxGapAt=0,maxGap=0;
            for(double gap:gaps){if(gap>maxGap){maxGap=gap;maxGapAt=elapsed;}elapsed+=gap;}
            Collections.sort(gaps);
            double p95=gaps.get((int)((gaps.size()-1)*.95));
            check(p95<35,"Intro pacing exceeded 35 ms at p95: "+p95);
            report.putString("stream","OK (Gallery launch/aperture/Albums/warm return): introFrames="+intro.get(0)+
                ", introP95GapMs="+p95+", introMaxGapMs="+gaps.get(gaps.size()-1)+", maxGapAtMs="+maxGapAt+
                ", windowFrames="+sorted.size()+"; warmReturnTested="+!inspectAlbum.isEmpty()+
                "; screenshotCapture="+capture+"; captures retained in externalFiles/launch-verification\n");
            result=Activity.RESULT_OK;
        } catch(Throwable error) {
            StringWriter text=new StringWriter();error.printStackTrace(new PrintWriter(text));report.putString("stream",text.toString());
        } finally {
            if(activity!=null)runOnMainSync(()->activity.getWindow().removeOnFrameMetricsAvailableListener(listener));
            metricsThread.quitSafely();finish(result,report);
        }
    }
}
