package vn.trolyqlda.app;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String ORIGIN = "https://trolyqlda.localapp/";
    private static final String PERM_NOTIFY = "android.permission.POST_NOTIFICATIONS";
    private static final int REQ_MIC = 7;
    private static final int REQ_NOTIFY = 8;

    private WebView web;
    private PermissionRequest pending;
    private TextToSpeech tts;
    private boolean ttsReady;
    private String ttsQueued;
    private boolean pageReady;
    private String openTaskId;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            Reminders.ensureChannel(this, nm);
        }

        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(16, 32, 43));
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(16, 32, 43));
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                int l, t, r, b;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars()
                            | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                    l = i.left; t = i.top; r = i.right; b = i.bottom;
                } else {
                    l = in.getSystemWindowInsetLeft(); t = in.getSystemWindowInsetTop();
                    r = in.getSystemWindowInsetRight(); b = in.getSystemWindowInsetBottom();
                }
                v.setPadding(l, t, r, b);
                return in;
            }
        });
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.startsWith(ORIGIN)) {
                    return false;
                }
                openExternal(url);
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (!url.startsWith(ORIGIN)) {
                    return null;
                }
                try {
                    if (url.equals(ORIGIN) || url.startsWith(ORIGIN + "index.html")) {
                        InputStream in = getAssets().open("index.html");
                        return new WebResourceResponse("text/html", "utf-8", in);
                    }
                } catch (Exception e) {
                    // fall through to the empty response
                }
                return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                deliverOpenTask();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            request.grant(new String[] { PermissionRequest.RESOURCE_AUDIO_CAPTURE });
                        } else {
                            pending = request;
                            requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, REQ_MIC);
                        }
                    }
                });
            }
        });

        openTaskId = getIntent() == null ? null : getIntent().getStringExtra(Reminders.EXTRA_ID);
        web.loadUrl(ORIGIN + "index.html");
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openTaskId = intent == null ? null : intent.getStringExtra(Reminders.EXTRA_ID);
        deliverOpenTask();
    }

    /** Opens the task whose notification was tapped, once the page can receive it. */
    private void deliverOpenTask() {
        if (!pageReady || openTaskId == null || web == null) {
            return;
        }
        String id = openTaskId;
        openTaskId = null;
        web.evaluateJavascript("window.onReminderOpen && window.onReminderOpen(" + JSONObject.quote(id) + ")", null);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_MIC || pending == null) {
            return;
        }
        PermissionRequest request = pending;
        pending = null;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            request.grant(new String[] { PermissionRequest.RESOURCE_AUDIO_CAPTURE });
        } else {
            request.deny();
        }
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private void openExternal(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            // no browser installed
        }
    }

    @Override
    public void onBackPressed() {
        if (web == null) {
            finish();
            return;
        }
        web.evaluateJavascript("(window.onAndroidBack && window.onAndroidBack()) ? '1' : '0'",
            new ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    if (value == null || !value.contains("1")) {
                        finish();
                    }
                }
            });
    }

    private void speakNow(String text) {
        if (tts == null) {
            ttsQueued = text;
            tts = new TextToSpeech(getApplicationContext(), new TextToSpeech.OnInitListener() {
                @Override
                public void onInit(int status) {
                    if (status != TextToSpeech.SUCCESS || tts == null) {
                        return;
                    }
                    tts.setLanguage(new Locale("vi", "VN"));
                    ttsReady = true;
                    if (ttsQueued != null) {
                        String q = ttsQueued;
                        ttsQueued = null;
                        tts.speak(q, TextToSpeech.QUEUE_FLUSH, null, "answer");
                    }
                }
            });
            return;
        }
        if (!ttsReady) {
            ttsQueued = text;
            return;
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "answer");
    }

    final class Bridge {
        @JavascriptInterface
        public void openUrl(final String url) {
            if (url == null || !(url.startsWith("https://"))) {
                return;
            }
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    openExternal(url);
                }
            });
        }

        @JavascriptInterface
        public void share(final String text) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_TEXT, text);
                    startActivity(Intent.createChooser(send, "Tro ly QLDA"));
                }
            });
        }

        @JavascriptInterface
        public void speak(final String text) {
            if (text == null || text.length() == 0) {
                return;
            }
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    speakNow(text);
                }
            });
        }

        @JavascriptInterface
        public void stopSpeak() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    ttsQueued = null;
                    if (tts != null) {
                        tts.stop();
                    }
                }
            });
        }

        @JavascriptInterface
        public void setReminder(String id, String whenMs, String title, String body) {
            if (id == null || whenMs == null) {
                return;
            }
            long when;
            try {
                when = Long.parseLong(whenMs);
            } catch (NumberFormatException e) {
                return;
            }
            Reminders.schedule(getApplicationContext(), id, when, title, body);
        }

        @JavascriptInterface
        public void cancelReminder(String id) {
            if (id != null) {
                Reminders.cancel(getApplicationContext(), id);
            }
        }

        @JavascriptInterface
        public void requestNotify() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(PERM_NOTIFY) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[] { PERM_NOTIFY }, REQ_NOTIFY);
                    }
                }
            });
        }

        @JavascriptInterface
        public void openNotifySettings() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                        i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                        startActivity(i);
                    } catch (Exception e) {
                        // settings screen not available on this device
                    }
                }
            });
        }

        @JavascriptInterface
        public void keepAwake(final boolean on) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (on) {
                        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    } else {
                        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    }
                }
            });
        }

        @JavascriptInterface
        public String version() {
            try {
                return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            } catch (Exception e) {
                return "";
            }
        }
    }
}
