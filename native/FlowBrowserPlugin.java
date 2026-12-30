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
import android.webkit.CookieManager;
import android.webkit.WebStorage;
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

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UnsupportedEncodingException;
import java.net.Authenticator;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;

import org.json.JSONObject;

@CapacitorPlugin(name = "FlowBrowser")
public class FlowBrowserPlugin extends Plugin {

    private WebView webView;
    private String proxyUser = "";
    private String proxyPass = "";
    private String deviceUserAgent = "";
    private String deviceLanguage = "en-US";
    private int deviceWidth = 390;
    private int deviceHeight = 844;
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
        s.setTextZoom(100);
        if (deviceUserAgent != null && !deviceUserAgent.isEmpty()) {
            s.setUserAgentString(deviceUserAgent);
        }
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

    /* Responsive/localization testing ke liye device preset:
       user-agent + Accept-Language. Canvas/WebGL spoof nahi hota. */
    @PluginMethod
    public void setDevice(PluginCall call) {
        deviceUserAgent = call.getString("userAgent", "");
        deviceLanguage = call.getString("language", "en-US");
        Integer w = call.getInt("width", 390);
        Integer h = call.getInt("height", 844);
        deviceWidth = w == null ? 390 : Math.max(280, w);
        deviceHeight = h == null ? 844 : Math.max(320, h);
        getActivity().runOnUiThread(() -> {
            WebView wv = ensureWebView();
            if (deviceUserAgent != null && !deviceUserAgent.isEmpty()) {
                wv.getSettings().setUserAgentString(deviceUserAgent);
            }
            JSObject ret = new JSObject();
            ret.put("ok", true);
            ret.put("width", deviceWidth);
            ret.put("height", deviceHeight);
            ret.put("language", deviceLanguage);
            call.resolve(ret);
        });
    }

    private Map<String, String> languageHeaders() {
        Map<String, String> headers = new HashMap<>();
        String lang = deviceLanguage == null || deviceLanguage.isEmpty()
                ? "en-US" : deviceLanguage;
        String base = lang.contains("-") ? lang.substring(0, lang.indexOf('-')) : lang;
        headers.put("Accept-Language", lang + "," + base + ";q=0.9,en;q=0.8");
        return headers;
    }

    @PluginMethod
    public void show(PluginCall call) {
        int x = call.getInt("x", 0);
        int y = call.getInt("y", 0);
        int w = call.getInt("w", 0);
        int h = call.getInt("h", 0);
        Integer scaleValue = call.getInt("scale", 100);
        final int scale = scaleValue == null ? 100
                : Math.max(1, Math.min(200, scaleValue));
        getActivity().runOnUiThread(() -> {
            WebView wv = ensureWebView();
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    Math.max(w, 1), Math.max(h, 1));
            lp.leftMargin = x;
            lp.topMargin = y;
            wv.setLayoutParams(lp);
            wv.setInitialScale(scale);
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
            ensureWebView().loadUrl(url, languageHeaders());
            call.resolve();
        });
    }

    @PluginMethod
    public void reload(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            if (webView != null) {
                String current = webView.getUrl();
                if (current != null && !current.isEmpty()
                        && !"about:blank".equals(current)) {
                    webView.loadUrl(current, languageHeaders());
                } else {
                    webView.reload();
                }
            }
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

    /* Session reset: cookies + web storage + cache/history clear.
       Fingerprint ya location kuch nahi badalta. */
    @PluginMethod
    public void resetSession(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            try {
                CookieManager cm = CookieManager.getInstance();
                cm.removeAllCookies(null);
                cm.flush();
                WebStorage.getInstance().deleteAllData();
                if (webView != null) {
                    webView.clearCache(true);
                    webView.clearHistory();
                    webView.clearFormData();
                    webView.evaluateJavascript(
                        "try{localStorage.clear();sessionStorage.clear();}catch(e){}", null);
                }
                JSObject ret = new JSObject();
                ret.put("ok", true);
                call.resolve(ret);
            } catch (Exception e) {
                call.reject("Session reset failed: " + e.getMessage());
            }
        });
    }

    /* IP detect native side se: host khaali = apni IP, host diya = us proxy ki IP.
       WebView fetch/CORS ka masla nahi aata. Ek API fail to doosri. */
    @PluginMethod
    public void detectIp(PluginCall call) {
        final String type = call.getString("type", "http");
        final String host = call.getString("host", "");
        final Integer port = call.getInt("port", 0);
        final String user = call.getString("username", "");
        final String pass = call.getString("password", "");
        final boolean useProxy = host != null && !host.trim().isEmpty()
                && port != null && port > 0;
        new Thread(() -> {
            Proxy proxy = null;
            if (useProxy) {
                Proxy.Type pt = "socks5".equals(type) ? Proxy.Type.SOCKS : Proxy.Type.HTTP;
                proxy = new Proxy(pt, new InetSocketAddress(host.trim(), port));
            }
            if (user != null && !user.isEmpty()) {
                final String u = user;
                final String pw = pass == null ? "" : pass;
                Authenticator.setDefault(new Authenticator() {
                    @Override
                    protected PasswordAuthentication getPasswordAuthentication() {
                        return new PasswordAuthentication(u, pw.toCharArray());
                    }
                });
            }
            String[][] apis = {
                {"https://ipapi.co/json/", "ip", "country_name", "city", "country_code", "timezone"},
                {"https://ipwho.is/", "ip", "country", "city", "country_code", "timezone"},
                {"https://freeipapi.com/api/json", "ipAddress", "countryName", "cityName", "countryCode", "timeZone"}
            };
            String lastErr = "Net issue";
            JSObject ipOnly = null;
            try {
                for (String[] api : apis) {
                    try {
                        JSONObject j = fetchJson(api[0], proxy);
                        if (j.has("success") && !j.optBoolean("success", true)) {
                            lastErr = j.optString("message", "IP API fail");
                            continue;
                        }
                        String ip = j.optString(api[1], "");
                        if (ip.isEmpty()) { lastErr = "IP nahi mili"; continue; }
                        JSObject ret = new JSObject();
                        ret.put("ok", true);
                        ret.put("ip", ip);
                        ret.put("country", j.optString(api[2], ""));
                        ret.put("city", j.optString(api[3], ""));
                        ret.put("code", j.optString(api[4], ""));
                        ret.put("timezone", tzOf(j, api[5]));
                        if (!ret.getString("country").isEmpty()) {
                            call.resolve(ret);
                            return;
                        }
                        if (ipOnly == null) ipOnly = ret;
                    } catch (Exception e) {
                        lastErr = cleanErr(e);
                    }
                }
                if (ipOnly == null) {
                    try {
                        JSONObject j = fetchJson("https://api.ipify.org?format=json", proxy);
                        String ip = j.optString("ip", "");
                        if (!ip.isEmpty()) {
                            ipOnly = new JSObject();
                            ipOnly.put("ok", true);
                            ipOnly.put("ip", ip);
                            ipOnly.put("country", "");
                            ipOnly.put("city", "");
                            ipOnly.put("code", "");
                            ipOnly.put("timezone", "");
                        }
                    } catch (Exception e) {
                        lastErr = cleanErr(e);
                    }
                }
                if (ipOnly != null && ipOnly.getString("country").isEmpty()) {
                    String ip = ipOnly.getString("ip");
                    String[][] geo = {
                        {"https://ipapi.co/" + ip + "/json/", "country_name", "city", "country_code", "timezone"},
                        {"https://ipwho.is/" + ip, "country", "city", "country_code", "timezone"}
                    };
                    for (String[] g : geo) {
                        try {
                            JSONObject j = fetchJson(g[0], proxy);
                            String country = j.optString(g[1], "");
                            if (!country.isEmpty()) {
                                ipOnly.put("country", country);
                                ipOnly.put("city", j.optString(g[2], ""));
                                ipOnly.put("code", j.optString(g[3], ""));
                                ipOnly.put("timezone", tzOf(j, g[4]));
                                break;
                            }
                        } catch (Exception e) {
                            lastErr = cleanErr(e);
                        }
                    }
                }
                if (ipOnly != null) {
                    call.resolve(ipOnly);
                } else {
                    call.reject((useProxy ? "Proxy se IP nahi mili — " : "IP nahi mili — ") + lastErr);
                }
            } finally {
                Authenticator.setDefault(null);
            }
        }).start();
    }

    /* timezone field: kabhi string, kabhi {id: "..."} object. Sirf app mein dikhane ke liye. */
    private static String tzOf(JSONObject j, String key) {
        Object v = j.opt(key);
        if (v instanceof JSONObject) return ((JSONObject) v).optString("id", "");
        return j.optString(key, "");
    }

    private static String cleanErr(Exception e) {
        String m = e.getMessage();
        if (m == null || m.isEmpty()) m = e.getClass().getSimpleName();
        if (m.contains("407")) return "Proxy username/password galat hai (407)";
        if (m.contains("timed out") || m.contains("timeout")) return "Time out — proxy ya net slow hai";
        if (m.contains("Unable to resolve host")) return "Address galat hai ya net band hai";
        if (m.contains("Connection refused")) return "Proxy ne connection mana kar diya — address/port check karo";
        return m;
    }

    private static JSONObject fetchJson(String url, Proxy proxy) throws Exception {
        HttpURLConnection conn = proxy == null
                ? (HttpURLConnection) new URL(url).openConnection()
                : (HttpURLConnection) new URL(url).openConnection(proxy);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);
        conn.setRequestProperty("User-Agent", "FlowPilot/1.4 Android");
        conn.setRequestProperty("Accept", "application/json");
        int code = conn.getResponseCode();
        InputStream in = code >= 200 && code < 400 ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (in != null) {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
        }
        conn.disconnect();
        if (code < 200 || code >= 400) {
            throw new Exception("HTTP " + code + " " + new URL(url).getHost());
        }
        return new JSONObject(sb.toString());
    }
}
