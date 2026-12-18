package com.capacitorjs.plugins.pushnotifications;

import android.Manifest;
import android.app.Activity;
import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.IntentCompat;
import androidx.core.content.PackageManagerCompat;
import androidx.core.content.UnusedAppRestrictionsConstants;
import com.google.common.util.concurrent.ListenableFuture;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import com.capacitorjs.plugins.pushnotifications.vollbild.VollbildAlarm;
import com.getcapacitor.*;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import com.google.firebase.messaging.CommonNotificationBuilder;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.NotificationParams;
import com.google.firebase.messaging.RemoteMessage;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

@CapacitorPlugin(
    name = "PushNotifications",
    permissions = @Permission(strings = { Manifest.permission.POST_NOTIFICATIONS }, alias = PushNotificationsPlugin.PUSH_NOTIFICATIONS)
)
public class PushNotificationsPlugin extends Plugin {

    static final String PUSH_NOTIFICATIONS = "receive";

    public static Bridge staticBridge = null;
    public static RemoteMessage lastMessage = null;
    public NotificationManager notificationManager;
    public MessagingService firebaseMessagingService;
    private NotificationChannelManager notificationChannelManager;

    private static final String EVENT_TOKEN_CHANGE = "registration";
    private static final String EVENT_TOKEN_ERROR = "registrationError";

    public void load() {
        notificationManager = (NotificationManager) getActivity().getSystemService(Context.NOTIFICATION_SERVICE);
        firebaseMessagingService = new MessagingService();

        staticBridge = this.bridge;
        if (lastMessage != null) {
            fireNotification(lastMessage);
            lastMessage = null;
        }

        notificationChannelManager = new NotificationChannelManager(getActivity(), notificationManager);
    }

    @Override
    protected void handleOnNewIntent(Intent data) {
        super.handleOnNewIntent(data);
        Bundle bundle = data.getExtras();
        if (bundle != null && bundle.containsKey("google.message_id")) {
            JSObject notificationJson = new JSObject();
            JSObject dataObject = new JSObject();
            for (String key : bundle.keySet()) {
                if (key.equals("google.message_id")) {
                    notificationJson.put("id", bundle.getString(key));
                } else {
                  try  
                  {
                    Log.i("handleOnNewIntent", key);
                    String valueStr = bundle.getString(key);
                    dataObject.put(key, valueStr);
                  } 
                  catch (Exception ex) {
                      Log.e("AcknowledgeService", "ackNotification exception : " + ex.getMessage());
                  }
                }
            }
            notificationJson.put("data", dataObject);
            JSObject actionJson = new JSObject();
            actionJson.put("actionId", "tap");
            actionJson.put("notification", notificationJson);
            notifyListeners("pushNotificationActionPerformed", actionJson, true);
            MessagingService.stopRingtone();
        }
    }

    @PluginMethod
    public void checkPermissions(PluginCall call) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            JSObject permissionsResultJSON = new JSObject();
            permissionsResultJSON.put("receive", "granted");
            call.resolve(permissionsResultJSON);
        } else {
            super.checkPermissions(call);
        }
    }

    @PluginMethod
    public void requestPermissions(PluginCall call) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || getPermissionState(PUSH_NOTIFICATIONS) == PermissionState.GRANTED) {
            JSObject permissionsResultJSON = new JSObject();
            permissionsResultJSON.put("receive", "granted");
            call.resolve(permissionsResultJSON);
        } else {
            requestPermissionForAlias(PUSH_NOTIFICATIONS, call, "permissionsCallback");
        }
    }

  @PluginMethod()
  public void openDndMenu(PluginCall call) {
    Activity myActivity = getActivity();

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      Intent intent = new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
      myActivity.startActivityForResult(intent, 0);
    }

    JSObject ret = new JSObject();
    ret.put("value", "true");
    call.resolve(ret);
  }

  @PluginMethod()
  public void checkPermissionsDND(PluginCall call) {
    Activity myActivity = getActivity();

    JSObject ret = new JSObject();
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      NotificationManager n = (NotificationManager) myActivity.getApplicationContext().getSystemService(Context.NOTIFICATION_SERVICE);
      if(n.isNotificationPolicyAccessGranted()) {
        ret.put("value", "true");
      } else {
        ret.put("value", "false");
      }
    } else {
      ret.put("value", "true");
    }
    call.resolve(ret);
  }

  private static final int NOTIFICATION_PERMISSION_REQUEST_CODE = 100;
  @PluginMethod
  public void requestPermissionsDND2(PluginCall call) {
      Context context = getContext();
      
      // Check and request POST_NOTIFICATIONS permission (Android 13+)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          if (ActivityCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS)
              != PackageManager.PERMISSION_GRANTED) {
              ActivityCompat.requestPermissions(getActivity(),
                      new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 
                      NOTIFICATION_PERMISSION_REQUEST_CODE);
          }
      }

      // Check and request Do Not Disturb access permission
      NotificationManager notificationManager = 
              (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
      
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && 
          !notificationManager.isNotificationPolicyAccessGranted()) {
          
          Intent intent = new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
          getActivity().startActivity(intent);
      }

      call.resolve();
  }

  @PluginMethod()
  public void requestPermissionsDND(PluginCall call) {
    Activity myActivity = getActivity();

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      NotificationManager n = (NotificationManager) myActivity.getApplicationContext().getSystemService(Context.NOTIFICATION_SERVICE);
      if(n.isNotificationPolicyAccessGranted()) {
        // AudioManager audioManager = (AudioManager) myActivity.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
        // audioManager.setRingerMode(AudioManager.RINGER_MODE_SILENT);
      }else{
        // Ask the user to grant access
        Intent intent = new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
        myActivity.startActivityForResult(intent, 0);
      }
    }
    JSObject ret = new JSObject();
    ret.put("value", "true");
    call.resolve(ret);
  }

  // Xiaomi (MIUI/HyperOS): ohne "Autostart" startet das System die App für eingehende Pushes nicht im Hintergrund.
  // Dafür gibt es keine öffentliche API, MIUI speichert die Einstellung als eigene AppOp
  private static final int MIUI_OP_AUTO_START = 10008;

  /** value: "true" erlaubt bzw. nicht nötig (kein Xiaomi), "false" nicht erlaubt, "unknown" nicht lesbar. required: Xiaomi Gerät */
  @PluginMethod
  public void checkAutostart(PluginCall call) {
    JSObject ret = new JSObject();
    boolean required = isXiaomi();
    ret.put("required", required);
    ret.put("value", required ? getMiuiAutostart() : "true");
    call.resolve(ret);
  }

  @PluginMethod
  public void openAutostartSettings(PluginCall call) {
    Intent intent = new Intent();
    intent.setComponent(new ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"));
    try {
      getActivity().startActivity(intent);
    } catch (ActivityNotFoundException | SecurityException e) {
      // ältere/neuere MIUI Versionen ohne diese Seite: App-Info, dort ist Autostart ebenfalls einstellbar
      Log.w("PushNotificationsPlugin", "autostart settings not available", e);
      getActivity().startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getContext().getPackageName(), null)));
    }
    call.resolve();
  }

  private static boolean isXiaomi() {
    return "xiaomi".equalsIgnoreCase(Build.MANUFACTURER);
  }

  private String getMiuiAutostart() {
    return getMiuiOp(MIUI_OP_AUTO_START, "autostart");
  }

  /** MIUI eigene AppOp: "true" erlaubt, "false" nicht erlaubt, "unknown" nicht lesbar */
  private String getMiuiOp(int op, String name) {
    try {
      AppOpsManager appOpsManager = (AppOpsManager) getContext().getSystemService(Context.APP_OPS_SERVICE);
      Method checkOpNoThrow = AppOpsManager.class.getMethod("checkOpNoThrow", int.class, int.class, String.class);
      int mode = (int) checkOpNoThrow.invoke(appOpsManager, op, Process.myUid(), getContext().getPackageName());
      Log.i("PushNotificationsPlugin", "MIUI " + name + " mode " + mode);
      if (mode == AppOpsManager.MODE_ALLOWED) {
        return "true";
      }
      if (mode == AppOpsManager.MODE_IGNORED) {
        return "false";
      }
    } catch (Exception e) {
      Log.w("PushNotificationsPlugin", "MIUI " + name + " not readable", e);
    }
    return "unknown";
  }

  // Xiaomi (MIUI/HyperOS) blockiert den Vollbild-Alarm ohne "Auf Sperrbildschirm anzeigen" und
  // "Pop-up-Fenster beim Ausführen im Hintergrund anzeigen" (eigene AppOps, keine öffentliche API)
  private static final int MIUI_OP_SHOW_WHEN_LOCKED = 10020;
  private static final int MIUI_OP_BACKGROUND_START_ACTIVITY = 10021;

  /**
   * Berechtigungen für den Vollbild-Alarm. required: für mindestens einen RIC ist Vollbild eingeschaltet.
   * fullScreenIntent: ab Android 14 "Vollbild-Benachrichtigungen" erlaubt (sonst immer true).
   * overlay: "Über anderen Apps einblenden", damit das Vollbild auch bei entsperrtem Gerät erscheint.
   * xiaomiLockscreen/xiaomiPopup: "true", "false" oder "unknown" (nicht lesbar), bei anderen Herstellern "true".
   */
  @PluginMethod
  public void checkFullScreenAlarm(PluginCall call) {
    Context context = getContext();
    boolean xiaomi = isXiaomi();
    JSObject ret = new JSObject();
    ret.put("required", VollbildAlarm.isRequired(context));
    ret.put("fullScreenIntent", VollbildAlarm.canUseFullScreenIntent(context));
    ret.put("overlay", Settings.canDrawOverlays(context));
    ret.put("xiaomi", xiaomi);
    ret.put("xiaomiLockscreen", xiaomi ? getMiuiOp(MIUI_OP_SHOW_WHEN_LOCKED, "show when locked") : "true");
    ret.put("xiaomiPopup", xiaomi ? getMiuiOp(MIUI_OP_BACKGROUND_START_ACTIVITY, "background start activity") : "true");
    call.resolve(ret);
  }

  /** Ab Android 14 die Einstellung "Vollbild-Benachrichtigungen" der App, davor die Benachrichtigungseinstellungen */
  @PluginMethod
  public void openFullScreenIntentSettings(PluginCall call) {
    String packageName = getContext().getPackageName();
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        && startSettings(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + packageName)))) {
      call.resolve();
      return;
    }
    if (!startSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))) {
      startSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)));
    }
    call.resolve();
  }

  /** "Über anderen Apps einblenden" (ab Android 11 öffnet Android die Liste aller Apps) */
  @PluginMethod
  public void openOverlaySettings(PluginCall call) {
    String packageName = getContext().getPackageName();
    if (!startSettings(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))) {
      startSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)));
    }
    call.resolve();
  }

  /**
   * "App-Aktivität bei Nichtnutzung pausieren" (App-Ruhezustand). Ab Android 12 (API_31) erhält eine pausierte App nach
   * einigen Monaten ohne Nutzung keine Pushes mehr (auch keine FCM-Nachrichten mit hoher Priorität), zudem werden die
   * Laufzeitberechtigungen (ab Android 13 auch Benachrichtigungen) zurückgesetzt. Android 11 bzw. die Nachrüstung über
   * Google Play (API_30, API_30_BACKPORT) setzen nur Laufzeitberechtigungen zurück, Benachrichtigungen sind dort keine
   * und Pushes kommen weiterhin an: für Alarmierungen nicht nötig.
   * value: "true" nicht aktiv bzw. ohne Auswirkung auf Pushes, "false" aktiv, "unknown" nicht lesbar
   */
  @PluginMethod
  public void checkUnusedAppRestrictions(PluginCall call) {
    final ListenableFuture<Integer> future;
    try {
      future = PackageManagerCompat.getUnusedAppRestrictionsStatus(getContext());
    } catch (RuntimeException e) {
      Log.w("PushNotificationsPlugin", "unused app restrictions not readable", e);
      call.resolve(new JSObject().put("value", "unknown"));
      return;
    }
    future.addListener(() -> {
      String value = "unknown";
      try {
        int status = future.get();
        Log.i("PushNotificationsPlugin", "unused app restrictions status " + status);
        if (status == UnusedAppRestrictionsConstants.API_31) {
          value = "false";
        } else if (status != UnusedAppRestrictionsConstants.ERROR) {
          value = "true";
        }
      } catch (Exception e) {
        Log.w("PushNotificationsPlugin", "unused app restrictions not readable", e);
      }
      call.resolve(new JSObject().put("value", value));
    }, ContextCompat.getMainExecutor(getContext()));
  }

  /** Einstellung "App-Aktivität bei Nichtnutzung pausieren" der App (Name je nach Android-Version unterschiedlich) */
  @PluginMethod
  public void openUnusedAppRestrictionsSettings(PluginCall call) {
    String packageName = getContext().getPackageName();
    Intent intent = null;
    try {
      intent = IntentCompat.createManageUnusedAppRestrictionsIntent(getContext(), packageName);
    } catch (RuntimeException e) {
      // auf dem Gerät nicht vorhanden (UnsupportedOperationException)
      Log.w("PushNotificationsPlugin", "unused app restrictions settings not available", e);
    }
    if (intent == null || !startSettings(intent)) {
      startSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)));
    }
    call.resolve();
  }

  /** Xiaomi "Weitere Berechtigungen" der App (Sperrbildschirm, Pop-up-Fenster im Hintergrund) */
  @PluginMethod
  public void openXiaomiPermissionSettings(PluginCall call) {
    String packageName = getContext().getPackageName();
    String[] activities = {
      "com.miui.permcenter.permissions.PermissionsEditorActivity",
      "com.miui.permcenter.permissions.AppPermissionsEditorActivity"
    };
    for (String activity : activities) {
      Intent intent = new Intent("miui.intent.action.APP_PERM_EDITOR");
      intent.setClassName("com.miui.securitycenter", activity);
      intent.putExtra("extra_pkgname", packageName);
      if (startSettings(intent)) {
        call.resolve();
        return;
      }
    }
    startSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)));
    call.resolve();
  }

  private boolean startSettings(Intent intent) {
    try {
      getActivity().startActivity(intent);
      return true;
    } catch (ActivityNotFoundException | SecurityException e) {
      Log.w("PushNotificationsPlugin", "settings not available " + intent, e);
      return false;
    }
  }

    private void areEnabledNotificationsBeforeAndroid13(PluginCall call) {
        JSObject permissionsResultJSON = new JSObject();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!notificationManager.areNotificationsEnabled()) {
                permissionsResultJSON.put("receive", "denied");
            } else {
                permissionsResultJSON.put("receive", "granted");
            }
        } else {
            permissionsResultJSON.put("receive", "granted");
        }

        call.resolve(permissionsResultJSON);
    }

    @PluginMethod
    public void register(PluginCall call) {
        FirebaseMessaging.getInstance().setAutoInitEnabled(true);
        FirebaseMessaging
            .getInstance()
            .getToken()
            .addOnCompleteListener(
                task -> {
                    if (!task.isSuccessful()) {
                        sendError(task.getException().getLocalizedMessage());
                        return;
                    }
                    sendToken(task.getResult());
                }
            );
        call.resolve();
    }

    @PluginMethod
    public void unregister(PluginCall call) {
        FirebaseMessaging.getInstance().setAutoInitEnabled(false);
        FirebaseMessaging.getInstance().deleteToken();
        call.resolve();
    }

    @PluginMethod
    public void getDeliveredNotifications(PluginCall call) {
        JSArray notifications = new JSArray();
        StatusBarNotification[] activeNotifications = notificationManager.getActiveNotifications();

        for (StatusBarNotification notif : activeNotifications) {
            JSObject jsNotif = new JSObject();

            jsNotif.put("id", notif.getId());
            jsNotif.put("tag", notif.getTag());

            Notification notification = notif.getNotification();
            if (notification != null) {
                jsNotif.put("title", notification.extras.getCharSequence(Notification.EXTRA_TITLE));
                jsNotif.put("body", notification.extras.getCharSequence(Notification.EXTRA_TEXT));
                jsNotif.put("group", notification.getGroup());
                jsNotif.put("groupSummary", 0 != (notification.flags & Notification.FLAG_GROUP_SUMMARY));

                JSObject extras = new JSObject();

                for (String key : notification.extras.keySet()) {
                    extras.put(key, notification.extras.getString(key));
                }

                jsNotif.put("data", extras);
            }

            notifications.put(jsNotif);
        }

        JSObject result = new JSObject();
        result.put("notifications", notifications);
        call.resolve(result);
    }

    @PluginMethod
    public void removeDeliveredNotifications(PluginCall call) {
        JSArray notifications = call.getArray("notifications");

        try {
            for (Object o : notifications.toList()) {
                if (o instanceof JSONObject) {
                    JSObject notif = JSObject.fromJSONObject((JSONObject) o);
                    String tag = notif.getString("tag");
                    Integer id = notif.getInteger("id");

                    if (tag == null) {
                        notificationManager.cancel(id);
                    } else {
                        notificationManager.cancel(tag, id);
                    }
                } else {
                    call.reject("Expected notifications to be a list of notification objects");
                }
            }
        } catch (JSONException e) {
            call.reject(e.getMessage());
        }

        call.resolve();
    }

    @PluginMethod
    public void removeAllDeliveredNotifications(PluginCall call) {
        notificationManager.cancelAll();
        call.resolve();
    }

    @PluginMethod
    public void createChannel(PluginCall call) {
        notificationChannelManager.createChannel(call);
    }

    @PluginMethod
    public void deleteChannel(PluginCall call) {
        notificationChannelManager.deleteChannel(call);
    }

    @PluginMethod
    public void listChannels(PluginCall call) {
        notificationChannelManager.listChannels(call);
    }

    public void sendToken(String token) {
        JSObject data = new JSObject();
        data.put("value", token);
        notifyListeners(EVENT_TOKEN_CHANGE, data, true);
    }

    public void sendError(String error) {
        JSObject data = new JSObject();
        data.put("error", error);
        notifyListeners(EVENT_TOKEN_ERROR, data, true);
    }

    public static void onNewToken(String newToken) {
        PushNotificationsPlugin pushPlugin = PushNotificationsPlugin.getPushNotificationsInstance();
        if (pushPlugin != null) {
            pushPlugin.sendToken(newToken);
        }
    }

    public static void sendRemoteMessage(RemoteMessage remoteMessage) {
        PushNotificationsPlugin pushPlugin = PushNotificationsPlugin.getPushNotificationsInstance();
        if (pushPlugin != null) {
            pushPlugin.fireNotification(remoteMessage);
        } else {
            lastMessage = remoteMessage;
        }
    }

    public void fireNotification(RemoteMessage remoteMessage) {
        JSObject remoteMessageData = new JSObject();

        JSObject data = new JSObject();
        remoteMessageData.put("id", remoteMessage.getMessageId());
        for (String key : remoteMessage.getData().keySet()) {
            Object value = remoteMessage.getData().get(key);
            data.put(key, value);
        }
        remoteMessageData.put("data", data);

        RemoteMessage.Notification notification = remoteMessage.getNotification();
        if (notification != null) {
            String title = notification.getTitle();
            String body = notification.getBody();
            String[] presentation = getConfig().getArray("presentationOptions");
            if (presentation != null) {
                // ab Capacitor 9 gibt es unter iOS kein "alert" mehr (stattdessen "banner"/"list"), Android zeigt bei allen drei an
                List<String> presentationList = Arrays.asList(presentation);
                if (presentationList.contains("alert") || presentationList.contains("banner") || presentationList.contains("list")) {
                    Bundle bundle = null;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        try {
                            ApplicationInfo applicationInfo = getContext()
                                .getPackageManager()
                                .getApplicationInfo(
                                    getContext().getPackageName(),
                                    PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA)
                                );
                            bundle = applicationInfo.metaData;
                        } catch (PackageManager.NameNotFoundException e) {
                            e.printStackTrace();
                        }
                    } else {
                        bundle = getBundleLegacy();
                    }

                    if (bundle != null) {
                        NotificationParams params = new NotificationParams(remoteMessage.toIntent().getExtras());

                        String channelId = CommonNotificationBuilder.getOrCreateChannel(
                            getContext(),
                            params.getNotificationChannelId(),
                            bundle
                        );
                        remoteMessageData.put("channelId", channelId);

                        CommonNotificationBuilder.DisplayNotificationInfo notificationInfo = CommonNotificationBuilder.createNotificationInfo(
                            getContext(),
                            getContext(),
                            params,
                            channelId,
                            bundle
                        );

                        notificationManager.notify(notificationInfo.tag, notificationInfo.id, notificationInfo.notificationBuilder.build());
                    }
                }
            }
            remoteMessageData.put("title", title);
            remoteMessageData.put("body", body);
            remoteMessageData.put("click_action", notification.getClickAction());

            Uri link = notification.getLink();
            if (link != null) {
                remoteMessageData.put("link", link.toString());
            }
        }

        notifyListeners("pushNotificationReceived", remoteMessageData, true);
    }

    public static PushNotificationsPlugin getPushNotificationsInstance() {
        if (staticBridge != null && staticBridge.getWebView() != null) {
            PluginHandle handle = staticBridge.getPlugin("PushNotifications");
            if (handle == null) {
                return null;
            }
            return (PushNotificationsPlugin) handle.getInstance();
        }
        return null;
    }

    @PermissionCallback
    private void permissionsCallback(PluginCall call) {
        this.checkPermissions(call);
    }

    @SuppressWarnings("deprecation")
    private Bundle getBundleLegacy() {
        try {
            ApplicationInfo applicationInfo = getContext()
                .getPackageManager()
                .getApplicationInfo(getContext().getPackageName(), PackageManager.GET_META_DATA);
            return applicationInfo.metaData;
        } catch (PackageManager.NameNotFoundException e) {
            e.printStackTrace();
            return null;
        }
    }
}
