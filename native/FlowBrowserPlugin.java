package studio.mintnest.flowpilot;

import android.app.Activity;
import android.graphics.Color;
import android.net.http.SslError;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.HttpAuthHandler;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.webkit.ProxyConfig;
import androidx.webkit.ProxyController;
import androidx.webkit.WebViewFeature;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.concurrent.Executor;

@CapacitorPlugin(name = "FlowBrowser")
public class FlowBrowserPlugin extends Plugin {

    private WebView webView;
    private String proxyUser = "";
    private String proxyPass = "";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor mainExecutor = main::post;

    private WebView ensureWebView() {
        if (webView != null) return webView;
        Activity act = getActivity();
        webView = new WebView(act);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        webView.setBackgroundColor(Color.WHITE);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedHttpAuthRequest(WebView view, HttpAuthHandler handler,
                                                  String host, String realm) {
                if (proxyUser != null && !proxyUser.isEmpty()) {
                    handler.proceed(proxyUser, proxyPass == null ? "" : proxyPass);
                } else {
                    handler.cancel();
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                JSObject data = new JSObject();
                data.put("url", url);
                notifyListeners("pageFinished", data);
            }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(1, 1);
        act.addContentView(webView, lp);
        webView.setVisibility(android.view.View.GONE);
        return webView;
    }

    private static String enc(String v) {
        try {
            return URLEncoder.encode(v, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return v;
        }
    }

    @PluginMethod
    public void setProxy(PluginCall call) {
        String type = call.getString("type", "http");
        String host = call.getString("host", "");
        Integer port = call.getInt("port", 0);
        proxyUser = call.getString("username", "");
        proxyPass = call.getString("password", "");
        if (host == null || host.isEmpty() || port == null || port == 0) {
            call.reject("Proxy address and port required");
            return;
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            call.reject("Proxy not supported on this device WebView");
            return;
        }
        String scheme = "socks5".equals(type) ? "socks5" : "http";
        String rule = scheme + "://";
        if (proxyUser != null && !proxyUser.isEmpty()) {
            rule += enc(proxyUser) + ":" + enc(proxyPass == null ? "" : proxyPass) + "@";
        }
        rule += host.trim() + ":" + port;
        try {
            ProxyConfig config = new ProxyConfig.Builder().addProxyRule(rule).build();
            ProxyController.getInstance().setProxyOverride(config, mainExecutor, () -> {
                JSObject ret = new JSObject();
                ret.put("ok", true);
                call.resolve(ret);
            });
        } catch (Exception e) {
            call.reject("Proxy set failed: " + e.getMessage());
        }
    }

    @PluginMethod
    public void clearProxy(PluginCall call) {
        proxyUser = "";
        proxyPass = "";
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            call.resolve();
            return;
        }
        ProxyController.getInstance().clearProxyOverride(mainExecutor, () -> call.resolve());
    }

    @PluginMethod
    public void show(PluginCall call) {
        int x = call.getInt("x", 0);
        int y = call.getInt("y", 0);
        int w = call.getInt("w", 0);
        int h = call.getInt("h", 0);
        getActivity().runOnUiThread(() -> {
            WebView wv = ensureWebView();
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    Math.max(w, 1), Math.max(h, 1));
            lp.leftMargin = x;
            lp.topMargin = y;
            wv.setLayoutParams(lp);
            wv.setVisibility(android.view.View.VISIBLE);
            wv.bringToFront();
            call.resolve();
        });
    }

    @PluginMethod
    public void hide(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            if (webView != null) webView.setVisibility(android.view.View.GONE);
            call.resolve();
        });
    }

    @PluginMethod
    public void load(PluginCall call) {
        String url = call.getString("url", "");
        getActivity().runOnUiThread(() -> {
            ensureWebView().loadUrl(url);
            call.resolve();
        });
    }

    @PluginMethod
    public void reload(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            if (webView != null) webView.reload();
            call.resolve();
        });
    }

    @PluginMethod
    public void scroll(PluginCall call) {
        int px = call.getInt("px", 600);
        getActivity().runOnUiThread(() -> {
            if (webView != null) {
                webView.evaluateJavascript(
                        "window.scrollBy(0," + px + ");", null);
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void eval(PluginCall call) {
        String code = call.getString("code", "");
        getActivity().runOnUiThread(() -> {
            WebView wv = ensureWebView();
            wv.evaluateJavascript(code, value -> {
                JSObject ret = new JSObject();
                ret.put("result", value == null ? "" : value);
                call.resolve(ret);
            });
        });
    }

    @PluginMethod
    public void back(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            JSObject ret = new JSObject();
            boolean can = webView != null && webView.canGoBack();
            if (can) webView.goBack();
            ret.put("wentBack", can);
            call.resolve(ret);
        });
    }
}
