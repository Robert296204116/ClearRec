package org.clearrec.uitest;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;
import org.json.JSONArray;

/** Separate emulator test APK. The notification timer never reaches uiautomator's idle state. */
public class Screen extends Instrumentation {
  private final JSONArray labels = new JSONArray();

  @Override
  public void onCreate(Bundle args) {
    super.onCreate(args);
    start();
  }

  @Override
  public void onStart() {
    super.onStart();
    android.app.UiAutomation ui = getUiAutomation();
    android.accessibilityservice.AccessibilityServiceInfo info = ui.getServiceInfo();
    info.flags |=
        android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
    ui.setServiceInfo(info);
    android.os.SystemClock.sleep(350);
    for (android.view.accessibility.AccessibilityWindowInfo window : ui.getWindows()) {
      collect(window.getRoot());
    }
    if (labels.length() == 0) collect(ui.getRootInActiveWindow());
    Bundle result = new Bundle();
    result.putString("nodes", labels.toString());
    finish(Activity.RESULT_OK, result);
  }

  private void collect(AccessibilityNodeInfo node) {
    if (node == null || !node.isVisibleToUser()) return;
    Rect r = new Rect();
    node.getBoundsInScreen(r);
    if (node.getText() != null || node.getContentDescription() != null)
      labels.put(
          new JSONArray()
              .put(String.valueOf(node.getPackageName()))
              .put(String.valueOf(node.getText()))
              .put(String.valueOf(node.getContentDescription()))
              .put(r.centerX())
              .put(r.centerY()));
    for (int k = 0; k < node.getChildCount(); k++) collect(node.getChild(k));
  }
}
