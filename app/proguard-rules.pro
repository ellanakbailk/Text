# Add project specific ProGuard rules here.
# For more details, see https://developer.android.com/build/shrink-code
#
# Keep the AccessibilityService implementation and its meta-data so it keeps working.
-keep public class * extends android.accessibilityservice.AccessibilityService {
    public <init>();
    public void onAccessibilityEvent(android.view.accessibility.AccessibilityEvent);
    public void onInterrupt();
    public void onServiceConnected();
}
