package io.github.yhyyops.yunjian;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.Locale;
import org.json.*;

final class Support {
    static final Charset UTF8 = StandardCharsets.UTF_8;
    static final class Problem extends RuntimeException {
        final int status;
        Problem(int s, String message) { super(message); status = s; }
    }

    static void require(boolean condition, int code, String error) {
        if (!condition) throw new Problem(code, error);
    }

    static JSONObject json(Object... pairs) {
        JSONObject obj = new JSONObject();
        try {
            for (int i = 0; i < pairs.length; i += 2)
                obj.put((String)pairs[i], pairs[i + 1] == null ? JSONObject.NULL : pairs[i + 1]);
        } catch (JSONException e) { throw new IllegalArgumentException(e); }
        return obj;
    }

    static byte[] bytes(InputStream stream, int limit) throws IOException {
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[32768];
            int n;
            while ((n = in.read(b)) != -1) {
                require(out.size() + n <= limit, 413, "文件超出大小限制");
                out.write(b, 0, n);
            }
            return out.toByteArray();
        }
    }

    static String string(byte[] data) {
        try { return UTF8.newDecoder().decode(ByteBuffer.wrap(data)).toString(); }
        catch (CharacterCodingException ex) { throw new Problem(415, "文件编码不是 UTF-8，请先导出查看"); }
    }

    static String hex(byte[] hash) {
        StringBuilder out = new StringBuilder();
        for (byte b : hash) out.append(String.format(Locale.ROOT, "%02x", b & 255));
        return out.toString();
    }

    static String sha(byte[] data) {
        try { return hex(MessageDigest.getInstance("SHA-256").digest(data)); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    static String id(String s) { return sha(s.toLowerCase(Locale.ROOT).getBytes(UTF8)).substring(0, 24); }

    static void write(Path dst, byte[] data) throws IOException {
        Files.createDirectories(dst.getParent());
        Path tmp = Files.createTempFile(dst.getParent(), ".yj-", ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(tmp.toFile())) {
                out.write(data);
                out.getFD().sync();
            }
            if (Files.isExecutable(dst)) require(tmp.toFile().setExecutable(true, true), 500, "无法保留原文件权限");
            Files.move(tmp, dst, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(tmp); }
    }

    // The caller owns this directory. Never follow a link out of it.
    static boolean emptyDirectory(File folder) {
        if (Files.isSymbolicLink(folder.toPath())) return false;
        File[] files = folder.listFiles();
        if (files == null) return false;
        boolean ok = true;
        for (File f : files) ok &= cleanTemp(f);
        return ok;
    }

    static boolean cleanTemp(File file) {
        if (!Files.isSymbolicLink(file.toPath()) && file.isDirectory()) emptyDirectory(file);
        return file.delete() || Files.notExists(file.toPath(), LinkOption.NOFOLLOW_LINKS);
    }

    static String safeError(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof Problem) return t.getMessage();
            if (t instanceof java.net.UnknownHostException) return "无法连接 GitHub，请检查网络。已下载的仓库仍可离线编辑。";
            if (t instanceof java.net.SocketTimeoutException) return "网络超时，请检查网络并刷新状态后再试。";
            if (t instanceof javax.net.ssl.SSLException) return "GitHub 安全连接失败，请检查系统时间、网络和证书。";
            String msg = String.valueOf(t.getMessage()).toLowerCase(Locale.ROOT);
            if (msg.contains("inflater has been closed"))
                return "安卓提前关闭了大文件解压器，请更新云笺后重试。";
            if (msg.contains("no space left on device") || msg.matches("(?s).*\\benospc\\b.*"))
                return "系统报告可用空间不足，请释放空间后重试。";
            if (msg.contains("file name too long") || msg.matches("(?s).*\\benametoolong\\b.*"))
                return "文件名或路径超过系统限制，请先在其他设备上缩短路径。";
            if (t instanceof AccessDeniedException || msg.matches("(?s).*\\b(eacces|erofs)\\b.*"))
                return "无法访问本机文件，请检查存储是否可用。";
            if (t instanceof NoSuchFileException) return "本机文件不存在，请刷新后重试。";
            if (msg.contains("not authorized") || msg.contains("authentication") || msg.contains("not permitted")
                    || msg.matches("(?s).*\\b(403|401)\\b.*"))
                return "GitHub 拒绝访问，请检查账号、令牌有效期和仓库的 Contents 权限。";
            if (msg.contains("not found") || msg.matches("(?s).*\\b404\\b.*")) return "找不到仓库或分支，请检查地址和访问权限。";
        }
        if (e instanceof org.eclipse.jgit.api.errors.GitAPIException)
            return "Git 操作未完成，请检查授权和网络，刷新状态后再试。";
        // Do not expose exception messages, which can contain private paths or credentials.
        return "操作未完成，请重试。若问题持续，请保留此提示（" + e.getClass().getSimpleName() + "）。";
    }

    private Support() {}
}
