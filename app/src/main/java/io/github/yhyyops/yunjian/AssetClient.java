package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import android.content.*;
import android.net.Uri;
import android.webkit.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** The WebView receives only bundled code. Git content can be read as data, never as executable assets. */
final class AssetClient extends WebViewClient {
    static final String HOST = "appassets.androidplatform.net";
    static final String ROOT = "https://" + HOST + "/";
    private final MainActivity context;
    private final Workbench workbench;
    private static final String POLICY = "default-src 'none'; script-src 'self' 'wasm-unsafe-eval'; "
        + "style-src 'self' 'unsafe-inline'; connect-src 'self' blob:; worker-src 'self' blob:; "
        + "font-src 'self' blob: data:; img-src 'self' data: blob:; frame-src 'none'; "
        + "base-uri 'none'; frame-ancestors 'none'; object-src 'none'; form-action 'none'";

    AssetClient(MainActivity c, Workbench w) { context = c; workbench = w; }

    static String mime(String path) {
        String ext = path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        switch (ext) {
            case "js": case "mjs": return "text/javascript";
            case "html": return "text/html";
            case "css": return "text/css";
            case "svg": return "image/svg+xml";
            case "wasm": return "application/wasm";
            case "woff": return "font/woff";
            case "woff2": return "font/woff2";
            case "ttf": return "font/ttf";
            case "md": case "txt": return "text/plain";
            case "pdf": return "application/pdf";
            case "doc": return "application/msword";
            case "docx": return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            default:
                String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                return type != null ? type : "application/octet-stream";
        }
    }

    private static WebResourceResponse denied() {
        return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", Collections.emptyMap(),
                new ByteArrayInputStream(new byte[0]));
    }

    @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        Uri url = request.getUrl();
        if (!"GET".equals(request.getMethod()) || !"https".equals(url.getScheme()) || !HOST.equals(url.getAuthority())) return denied();
        String path = url.getPath();
        if (path == null || path.contains("..") || path.contains("\\") || path.indexOf('\0') != -1) return denied();
        if (path.equals("/")) path = "/index.html";
        Map<String,String> headers = new HashMap<>();
        headers.put("X-Content-Type-Options", "nosniff");
        headers.put("Referrer-Policy", "no-referrer");
        headers.put("Cache-Control", "no-store");
        try {
            String type;
            InputStream stream;
            if (path.startsWith("/api/")) {
                if (request.isForMainFrame()) return denied();
                String file = url.getQueryParameter("path");
                String id = url.getQueryParameter("repo");
                if (id == null || file == null) return denied();
                headers.put("Content-Security-Policy", "sandbox; default-src 'none'; style-src 'unsafe-inline'");
                if (path.equals("/api/wordImage")) {
                    String entry = url.getQueryParameter("entry");
                    if (entry == null) return denied();
                    Path doc = workbench.files(id).wordFile(file);
                    byte[] image = DocxReader.image(doc, entry);
                    type = mime(entry);
                    if (!type.matches("image/(png|jpeg|gif|webp)")) return denied();
                    headers.put("Content-Length", String.valueOf(image.length));
                    stream = new ByteArrayInputStream(image);
                } else {
                    String kind = LocalFiles.kind(file);
                    boolean pdf = path.equals("/api/pdfFile") && kind.equals("pdf");
                    if (!pdf && !(path.equals("/api/image") && kind.equals("image"))) return denied();
                    Path p = workbench.files(id).existing(file);
                    long length = Files.size(p);
                    if (length > LocalFiles.IMPORT_LIMIT) return denied();
                    headers.put("Content-Length", String.valueOf(length));
                    type = mime(file);
                    stream = Files.newInputStream(p);
                }
            } else {
                String asset = path.substring(1);
                if (!asset.matches("[a-zA-Z0-9_./+-]+")) return denied();
                headers.put("Content-Security-Policy", POLICY);
                type = mime(asset);
                stream = context.getAssets().open(asset);
            }
            return new WebResourceResponse(type, type.startsWith("text/") ? "UTF-8" : null, 200, "OK", headers, stream);
        } catch (Exception ex) { return denied(); }
    }

    @Override public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError error) {
        if (req.isForMainFrame() || (!context.isReady() && req.getUrl().getPath() != null
                && req.getUrl().getPath().endsWith(".js"))) {
            context.failed("无法载入本地界面，请检查 Android System WebView。错误码 " + error.getErrorCode());
        }
    }

    @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
        context.failed("系统中断了网页渲染。重新打开后，可从本机恢复已暂存的草稿。");
        return true;
    }

    @Override public void onPageFinished(WebView view, String url) {
        if (AssetClient.ROOT.concat("index.html").equals(url)) context.onLocalPage(view);
    }

    static void external(Context c, String link) {
        Uri url = Uri.parse(link);
        if (!"https".equals(url.getScheme()) && !"http".equals(url.getScheme())) return;
        if (url.getHost() == null || url.getUserInfo() != null || HOST.equals(url.getHost())) return;
        try { c.startActivity(new Intent(Intent.ACTION_VIEW, url).addCategory(Intent.CATEGORY_BROWSABLE)); }
        catch (ActivityNotFoundException e) {
            android.widget.Toast.makeText(c, "请先安装浏览器", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
        if (req.isForMainFrame() && req.hasGesture()) external(context, req.getUrl().toString());
        return true;
    }
}
