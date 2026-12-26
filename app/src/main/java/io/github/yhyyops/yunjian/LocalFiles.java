package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

final class LocalFiles {
    static final int TEXT_LIMIT = 2 * 1024 * 1024;
    static final int IMPORT_LIMIT = 64 * 1024 * 1024;
    private static final String TEXT = " md markdown txt csv tsv py tex bib json yaml yml toml c cpp h js ts m rs go cxx cc hpp hxx hh cu cuh cs java kt kts scala sql r jl lua swift rb php jsonc jsonl ini jsx jsxinc tsx mjs cjs mts cts html htm xml vue css scss sass less svelte dart sh zsh fish ps1 bat uvproj uvprojx uvopt uvoptx sct ioc ld cmproject xsd xsl xslt vcxproj csproj props resx plist gradle kml gpx rst mdx log cmake hcl conf proto msg srv launch urdf xacro ino f f90 s asm pl ipynb matlab properties cfg lock patch diff graphql bzl pro ";
    private static final String NAMES = " readme license licence copyright changelog authors notice makefile dockerfile cmakelists.txt procfile gemfile rust-toolchain justfile ";
    private static final Set<String> DOTS = new HashSet<>(Arrays.asList(".gitignore", ".gitattributes", ".editorconfig", ".prettierrc", ".clang-format", ".dockerignore", ".gitmodules", ".env.example"));
    private static final Set<String> SKIP = new HashSet<>(Arrays.asList("node_modules", "__pycache__", "venv", "vendor-cache"));
    final Path tree, history;
    LocalFiles(Path project) {
        tree = project.resolve("tree");
        history = project.resolve("history");
    }

    static boolean permitted(String path) {
        if (path == null || path.isEmpty() || path.length() > 3000 || path.startsWith("/")) return false;
        String[] parts = path.split("/", -1);
        if (parts.length > 96) return false;
        for (int i = 0; i < parts.length; i++) {
            String name = parts[i];
            if (name.isEmpty() || name.startsWith("~") || name.getBytes(UTF8).length > 250
                    || name.matches("(?s).*[\\\\\\x00-\\x1f\\x7f].*") || SKIP.contains(name)) return false;
            if (name.startsWith(".") && (i != parts.length - 1 || !DOTS.contains(name))) return false;
        }
        String lower = path.toLowerCase(Locale.ROOT);
        return !lower.matches(".*\\.(key|pfx|pem|p12|keystore|jks|p8|ppk|kdbx|der)$")
            && !lower.matches("(.*/)?(id_rsa|id_ecdsa|id_ed25519|credentials\\.json|local\\.properties|secrets?\\.json)$");
    }

    Path resolve(String file) throws IOException {
        require(permitted(file), 400, "该路径不可用或含敏感文件");
        Path path = tree;
        for (String part : file.split("/")) {
            path = path.resolve(part);
            require(!Files.isSymbolicLink(path), 400, "不能读写符号链接");
        }
        require(path.normalize().startsWith(tree), 400, "文件路径无效");
        return path;
    }

    Path existing(String file) throws IOException {
        Path p = resolve(file);
        require(Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS), 404, "文件不存在，请刷新列表");
        return p;
    }

    static String kind(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1) : "";
        if (ext.equals("md") || ext.equals("markdown")) return "md";
        if (ext.equals("pdf")) return "pdf";
        if (ext.equals("doc") || ext.equals("docx")) return "word";
        if (ext.matches("jpg|jpeg|png|gif|webp|svg")) return "image";
        if ((!ext.isEmpty() && !ext.contains(" ") && TEXT.contains(" " + ext + " "))
                || (!name.contains(" ") && NAMES.contains(" " + name + " ")) || DOTS.contains(name)) return "text";
        return "binary";
    }

    static boolean textKind(String kind) { return "text".equals(kind) || "md".equals(kind); }

    private JSONObject meta(String name, Path file) throws Exception {
        long length = Files.size(file);
        String kind = kind(name);
        if (textKind(kind) && length > TEXT_LIMIT) kind = "oversize";
        return json("path", name, "size", length, "kind", kind,
            "writable", textKind(kind) && !file.getFileName().toString().startsWith("."),
            "modified", Files.getLastModifiedTime(file).toMillis());
    }

    private interface Visitor {
        void visit(String path, Path file) throws Exception;
    }

    private int walk(Path folder, int count, Visitor visitor) throws Exception {
        File[] entries = folder.toFile().listFiles();
        require(entries != null, 500, "无法读取项目目录");
        Arrays.sort(entries);
        for (File entry : entries) {
            Path p = entry.toPath();
            String name = tree.relativize(p).toString();
            if (!permitted(name) || Files.isSymbolicLink(p)) continue;
            if (entry.isDirectory()) count = walk(p, count, visitor);
            else if (entry.isFile()) {
                require(++count <= 30000, 413, "仓库可见文件超过 3 万个，暂时无法载入");
                if (visitor != null) visitor.visit(name, p);
            }
        }
        return count;
    }

    JSONArray list() throws Exception {
        JSONArray items = new JSONArray();
        walk(tree, 0, (name, path) -> items.put(meta(name, path)));
        return items;
    }

    int count() throws Exception {
        return walk(tree, 0, null);
    }

    JSONObject initialBadges() throws Exception {
        JSONObject added = new JSONObject();
        walk(tree, 0, (name, path) -> {
            if (added.length() < 1500) added.put(name, "A");
        });
        return added;
    }

    /** A bounded, read-only sample for the first screen of Markdown entries. */
    JSONObject excerpts(JSONArray paths) throws Exception {
        require(paths.length() <= 24, 400, "每次最多预览 24 篇文档");
        JSONObject result = new JSONObject();
        byte[] prefix = new byte[4096];
        for (int i = 0; i < paths.length(); i++) {
            String name = paths.getString(i);
            if (!permitted(name) || !"md".equals(kind(name))) continue;
            try (InputStream stream = Files.newInputStream(existing(name))) {
                int count = stream.read(prefix);
                if (count > 0) {
                    String sample = new String(prefix, 0, count, UTF8);
                    if (sample.indexOf('\0') == -1) result.put(name, sample);
                }
            } catch (IOException | Problem ignored) {
                // A race with a refresh should not hide the whole directory.
            }
        }
        return result;
    }

    static String decoded(byte[] data) {
        String text = string(data);
        require(text.indexOf('\0') == -1, 415, "此文件包含二进制内容");
        if (text.startsWith("\ufeff")) text = text.substring(1);
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private byte[] read(Path p) throws Exception {
        require(Files.size(p) <= TEXT_LIMIT, 413, "文本大于 2 MB，请导出后阅读");
        return bytes(Files.newInputStream(p), TEXT_LIMIT);
    }

    JSONObject text(String file) throws Exception {
        Path path = existing(file);
        require(textKind(kind(file)), 415, "此文件不是可编辑的文本");
        byte[] data = read(path);
        return meta(file, path).put("version", sha(data)).put("text", decoded(data));
    }

    Path wordFile(String name) throws IOException {
        require("word".equals(kind(name)), 415, "请选择 .doc 或 .docx 文档");
        Path path = existing(name);
        require(Files.size(path) <= IMPORT_LIMIT, 413, "Word 文件超过 64 MB，请导出原文件后阅读");
        return path;
    }

    JSONObject word(String name) throws Exception {
        Path file = wordFile(name);
        // A WPS or Word file saved with the wrong extension can still be a valid document.
        byte[] header = new byte[64];
        try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
            in.readFully(header);
        } catch (EOFException e) {
            throw new Problem(415, "文档为空或不完整，请核对原文件");
        }
        if (new String(header, UTF8).startsWith("version https://git-lfs.github.com/spec/"))
            throw new Problem(415, "这是 Git LFS 文件指针，仓库中没有下载到 Word 正文");
        try {
            if (header[0] == 'P' && header[1] == 'K') return DocxReader.read(file).put("format", "docx");
            require((header[0] & 255) == 0xd0 && (header[1] & 255) == 0xcf, 415,
                    "无法识别这种 Word 格式，请用 Word 或 WPS 另存为 .docx 后再试");
            String text = LegacyWord.read(file);
            JSONArray blocks = new JSONArray();
            int start = 0;
            for (int i = 0; i <= text.length(); i++) {
                if (i != text.length() && text.charAt(i) != '\n') continue;
                if (i > start) {
                    require(blocks.length() < 15000, 413, "文档段落过多，请导出原文件后阅读");
                    blocks.put(json("text", text.substring(start, i)));
                }
                start = i + 1;
            }
            require(blocks.length() > 0, 415, "没有可预览的正文，请导出原文件后阅读");
            JSONObject result = json("format", "doc", "blocks", blocks);
            require(result.toString().getBytes(UTF8).length <= 3 * 1024 * 1024, 413,
                    "Word 正文过长，请导出原文件后阅读");
            return result;
        } catch (Problem p) { throw p; }
        catch (Exception malformed) {
            throw new Problem(415, "无法读取 Word 文档，请确认文件完整且未加密");
        }
    }

    private Path snapshots(String file) { return history.resolve(sha(file.getBytes(UTF8))); }

    private List<Path> versions(String file) throws IOException {
        List<Path> versions = new ArrayList<>();
        Path dir = snapshots(file);
        if (Files.isDirectory(dir)) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
                for (Path p : ds) if (p.getFileName().toString().matches("[0-9]{13,17}")) versions.add(p);
            }
        }
        versions.sort(Collections.reverseOrder());
        return versions;
    }

    JSONObject history(String file, String key) throws Exception {
        resolve(file);
        JSONArray list = new JSONArray();
        for (Path p : versions(file)) {
            String id = p.getFileName().toString();
            if (key.equals(id)) return json("text", decoded(read(p)));
            list.put(json("id", id, "time", Long.valueOf(id), "size", Files.size(p)));
        }
        require(key.isEmpty(), 404, "找不到保存历史");
        return json("entries", list);
    }

    JSONObject save(JSONObject data, boolean create) throws Exception {
        String name = data.getString("path");
        String text = data.getString("text");
        Path dst = resolve(name);
        require(textKind(kind(name)) && !dst.getFileName().toString().startsWith("."), 415, "请选择支持的文本格式");
        require(text.indexOf('\0') == -1 && UTF8.newEncoder().canEncode(text), 415, "请使用有效的 UTF-8 文本");
        boolean exists = Files.exists(dst, LinkOption.NOFOLLOW_LINKS);
        require(create ? !exists : exists, 409, create ? "文件已存在，请换一个文件名" : "文件已移走，请另存草稿");
        byte[] original = null;
        if (!create) {
            original = read(existing(name));
            require(sha(original).equals(data.optString("version")), 409, "本地版本已变化，请先另存草稿");
            decoded(original);
            String before = string(original);
            if (before.contains("\r\n")) text = text.replace("\r\n", "\n").replace("\n", "\r\n");
            if (before.startsWith("\ufeff")) text = "\ufeff" + text;
        }
        byte[] next = text.getBytes(UTF8);
        require(next.length <= TEXT_LIMIT, 413, "文本超过 2 MB");
        if (!create && !Arrays.equals(next, original)) {
            Path dir = snapshots(name);
            long time = System.currentTimeMillis();
            while (Files.exists(dir.resolve(Long.toString(time)))) time++;
            write(dir.resolve(Long.toString(time)), original);
            List<Path> versions = versions(name);
            for (int i = 20; i < versions.size(); i++) Files.deleteIfExists(versions.get(i));
        }
        if (!Arrays.equals(next, original)) write(dst, next);
        return meta(name, dst).put("version", sha(next));
    }

    JSONObject importFile(String name, InputStream source) throws Exception {
        require(!name.contains("/") && !"binary".equals(kind(name)) && !name.startsWith("."), 415, "请选择文本、Word、图片或 PDF 文件");
        Path path = resolve(name);
        require(!Files.exists(path), 409, "同名文件已存在，请重命名后再导入");
        if (textKind(kind(name))) {
            byte[] b = bytes(source, TEXT_LIMIT);
            decoded(b);
            write(path, b);
        } else {
            // Keep large documents and images off the app's Java heap.
            Path temp = Files.createTempFile(tree, ".yj-import-", ".tmp");
            try {
                try (FileOutputStream output = new FileOutputStream(temp.toFile())) {
                    byte[] buffer = new byte[65536];
                    int total = 0;
                    for (int n; (n = source.read(buffer)) != -1;) {
                        total += n;
                        require(total <= IMPORT_LIMIT, 413, "导入的文件超过 64 MB");
                        output.write(buffer, 0, n);
                    }
                    output.getFD().sync();
                }
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE);
            } finally { Files.deleteIfExists(temp); }
        }
        return meta(name, path);
    }
}
