package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import java.io.*;
import java.net.URI;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;
import javax.xml.parsers.SAXParserFactory;
import org.json.*;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

/** Offline, read-only WordprocessingML. Return data only, never HTML, executable content or URLs. */
final class DocxReader {
    private static final int MB = 1024 * 1024;
    private static final String INVALID = "无法读取 Word 文档，请检查文件是否完整或已加密，也可导出原文件查看。";
    private static final String LARGE = "Word 文档内容过多，超出本机预览限制，请导出原文件查看。";
    private static final String BAD_IMAGE = "图片格式不支持、已损坏或尺寸过大";
    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String WS = "http://purl.oclc.org/ooxml/wordprocessingml/main";
    private static final String M = "http://schemas.openxmlformats.org/officeDocument/2006/math";
    private static final String MS = "http://purl.oclc.org/ooxml/officeDocument/math";
    private static final String R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String RS = "http://purl.oclc.org/ooxml/officeDocument/relationships";
    private static final String MC = "http://schemas.openxmlformats.org/markup-compatibility/2006";
    private static final Pattern HEADING = Pattern.compile("(?:heading|标题|標題)[ _-]*([1-6])", Pattern.CASE_INSENSITIVE);
    private static final int BOLD = 1, ITALIC = 2, UNDERLINE = 4, SUP = 8, SUB = 16, HIDDEN = 32;

    static JSONObject read(Path path) throws Exception {
        try (ZipFile zip = open(path)) {
            Parts parts = new Parts();
            parse(zip, "word/_rels/document.xml.rels", MB, parts);
            parse(zip, "word/styles.xml", 2 * MB, parts);
            parse(zip, "word/numbering.xml", 2 * MB, parts);
            Document doc = new Document(parts, zip);
            parse(zip, "word/document.xml", 16 * MB, doc);
            require(doc.hasBody, 415, INVALID);
            return json("blocks", doc.blocks, "limited", doc.limited);
        } catch (Problem e) { throw e; }
        catch (Exception e) { throw new Problem(415, INVALID); }
    }

    // No files are extracted. Check the central directory before ZipFile allocates its index.
    private static ZipFile open(Path path) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
            long size = file.length();
            require(size <= 64 * MB, 413, "Word 文档超过 64 MB，请导出原文件查看。");
            int n = (int)Math.min(size, 65535 + 22);
            byte[] end = new byte[n];
            file.seek(size - n);
            file.readFully(end);
            int at = n - 22;
            while (at >= 0 && (little(end, at, 4) != 0x06054b50 || at + 22 + little(end, at + 20, 2) != n)) at--;
            require(at >= 0, 415, INVALID);
            int length = little(end, at + 12, 4);
            require(length > 0 && length <= 2 * MB && little(end, at + 10, 2) <= 4096, 413, LARGE);
        }
        return new ZipFile(path.toFile());
    }

    private static byte[] contents(ZipFile zip, ZipEntry entry, int limit) throws IOException {
        long size = entry.getSize();
        require(size >= 0 && size <= limit, 413, LARGE);
        byte[] data = new byte[(int) size];
        try (DataInputStream in = new DataInputStream(zip.getInputStream(entry))) {
            in.readFully(data);
            require(in.read() == -1, 415, INVALID);
        }
        CRC32 crc = new CRC32();
        crc.update(data);
        require(crc.getValue() == entry.getCrc(), 415, INVALID);
        return data;
    }

    // Android's Expat and the desktop SAX implementation support different feature flags.
    // Only decode UTF-8/16 and reject declarations before the parser sees them, on both.
    private static void parse(ZipFile zip, String name, int limit, Handler handler) throws Exception {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) return;
        byte[] bytes = contents(zip, entry, limit);
        require(bytes.length >= 4, 415, INVALID);
        int first = little(bytes, 0, 2);
        Charset encoding = first == 0xfeff || first == 0x3c ? StandardCharsets.UTF_16LE :
                first == 0xfffe || first == 0x3c00 ? StandardCharsets.UTF_16BE : UTF8;
        int start = (first == 0xfeff || first == 0xfffe) ? 2 : (little(bytes, 0, 3) == 0xbfbbef ? 3 : 0);
        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(true);
        XMLReader parser = factory.newSAXParser().getXMLReader();
        parser.setContentHandler(handler);
        parser.setErrorHandler(handler);
        parser.setEntityResolver(handler);
        try (Reader xml = new SafeXml(new InputStreamReader(
                new ByteArrayInputStream(bytes, start, bytes.length - start), encoding.newDecoder()))) {
            parser.parse(new InputSource(xml));
        }
    }

    private static final class SafeXml extends FilterReader {
        private static final String DTD = "<!DOCTYPE";
        private int matched;
        SafeXml(Reader reader) { super(reader); }
        private void check(int c) {
            matched = c == DTD.charAt(matched) ? matched + 1 : c == '<' ? 1 : 0;
            require(matched < DTD.length() && c != 0, 415, INVALID);
        }
        @Override public int read() throws IOException {
            int c = super.read();
            check(c);
            return c;
        }
        @Override public int read(char[] chars, int offset, int count) throws IOException {
            int n = super.read(chars, offset, count);
            for (int i = 0; i < n; i++) check(chars[offset+i]);
            return n;
        }
        @Override public long skip(long count) throws IOException { throw new IOException(); }
    }

    private static boolean word(String uri) { return W.equals(uri) || WS.equals(uri); }

    private static String attr(Attributes a, String key) {
        String v = a.getValue(W, key);
        if (v == null) v = a.getValue(WS, key);
        return v == null ? "" : v;
    }

    private static int number(String s, int fallback) {
        try { return Integer.parseInt(s); } catch (NumberFormatException ignored) { return fallback; }
    }

    private static int heading(String style) {
        if ("Title".equalsIgnoreCase(style) || "标题".equals(style) || "標題".equals(style)) return 1;
        Matcher match = HEADING.matcher(style.trim());
        return match.matches() ? number(match.group(1), 0) : 0;
    }

    private abstract static class Handler extends DefaultHandler {
        int depth, nodes, skip;
        @Override public final InputSource resolveEntity(String publicId, String systemId) throws SAXException {
            throw new SAXException();
        }
        final void ignore() { skip = depth; }
        @Override public final void startElement(String ns, String n, String q, Attributes a) {
            require(++depth <= 96 && ++nodes <= 450000 && a.getLength() <= 128, 413, LARGE);
            if (skip != 0) return;
            for (int i = 0; i < a.getLength(); i++) require(a.getValue(i).length() <= 8192, 413, LARGE);
            start(ns, n, a);
        }
        @Override public final void endElement(String ns, String n, String q) {
            if (skip == depth) skip = 0;
            else if (skip == 0) end(ns, n);
            depth--;
        }
        abstract void start(String ns, String n, Attributes a);
        void end(String ns, String n) {}
    }

    // Interpret a useful subset of styles and list definitions. Never dereference a URL.
    private static final class Parts extends Handler {
        final Map<String,String> images = new HashMap<>(), bases = new HashMap<>(), lists = new HashMap<>();
        final Map<String,Integer> levels = new HashMap<>();
        final Map<String,String> styleLists = new HashMap<>();
        final Map<String,Numbering> formats = new HashMap<>();
        final Map<String,int[]> counts = new HashMap<>();
        String style, list, definition;
        Numbering level;

        @Override void start(String ns, String n, Attributes a) {
            if (n.equals("Relationship") && ("http://schemas.openxmlformats.org/package/2006/relationships".equals(ns)
                    || "http://purl.oclc.org/ooxml/package/relationships".equals(ns))) {
                String type = a.getValue("Type"), mode = a.getValue("TargetMode"), id = a.getValue("Id");
                if (id == null || (mode != null && !"Internal".equalsIgnoreCase(mode))
                        || (!(R + "/image").equals(type) && !(RS + "/image").equals(type))) return;
                String target = a.getValue("Target");
                if (target == null || target.length() > 500) return;
                try {
                    if (target.indexOf('%') >= 0) {
                        URI ref = new URI(target);
                        if (ref.isAbsolute() || ref.getAuthority() != null || ref.getFragment() != null
                                || ref.getQuery() != null) return;
                        target = ref.getPath();
                    }
                } catch (Exception e) { return; }
                if (target == null) return;
                target = target.startsWith("/") ? target.substring(1) : "word/" + target;
                if (media(target)) images.put(id, target);
                return;
            }
            if (!word(ns)) return;
            String value = attr(a, "val");
            if (n.equals("style")) style = attr(a, "styleId");
            else if (style != null) {
                if (n.equals("name") && heading(value) > 0) levels.put(style, heading(value));
                if (n.equals("basedOn")) bases.put(style, value);
                if (n.equals("numId")) styleLists.put(style, value);
                if (n.equals("outlineLvl")) levels.put(style, number(value, 9) + 1);
            } else if (n.equals("num")) list = attr(a, "numId");
            else if (n.equals("abstractNum")) definition = attr(a, "abstractNumId");
            else if (n.equals("abstractNumId") && list != null) lists.put(list, value);
            else if (n.equals("lvl") && definition != null) {
                level = new Numbering();
                formats.put(definition + ":" + attr(a, "ilvl"), level);
            } else if (level != null) {
                if (n.equals("numFmt")) level.format = value;
                if (n.equals("start")) level.start = Math.max(0, Math.min(number(value, 1), 99999));
                if (n.equals("lvlText") && value.length() < 48) level.template = value;
            }
        }
        @Override void end(String ns, String n) {
            if (!word(ns)) return;
            if (n.equals("style")) style = null;
            if (n.equals("num")) list = null;
            if (n.equals("abstractNum")) definition = null;
            if (n.equals("lvl")) level = null;
        }
        int level(String id) {
            for (int i = 0; id != null && i < 16; i++) {
                Integer level = levels.get(id);
                if (level != null) return level;
                int direct = heading(id);
                if (direct != 0) return direct;
                id = bases.get(id);
            }
            return 0;
        }
        String prefix(String id, int index, String style) {
            for (int i = 0; id.isEmpty() && style != null && i < 16; i++) {
                if (styleLists.containsKey(style)) id = styleLists.get(style);
                style = bases.get(style);
            }
            if (id.isEmpty() || "0".equals(id)) return "";
            String indent = "　　　　　　　　".substring(0, index);
            String key = lists.get(id);
            Numbering item = formats.get(key + ":" + index);
            if (item == null || "bullet".equals(item.format)) return indent + "• ";
            if ("none".equals(item.format)) return "";
            int[] state = counts.get(id);
            if (state == null) counts.put(id, state = new int[9]);
            state[index]++;
            Arrays.fill(state, index + 1, state.length, 0);
            String template = item.template == null ? "%" + (index+1) + "." : item.template;
            for (int i = 0; i <= index; i++) {
                Numbering f = formats.get(key + ":" + i);
                int value = (f == null ? 1 : f.start) + Math.max(0, state[i] - 1);
                String token = Integer.toString(value);
                if (f != null && value >= 1 && value <= 26) {
                    if (f.format.equals("lowerLetter")) token = String.valueOf((char)('a' + value - 1));
                    if (f.format.equals("upperLetter")) token = String.valueOf((char)('A' + value - 1));
                }
                template = template.replace("%" + (i+1), token);
            }
            return indent + template + " ";
        }
    }

    private static final class Numbering {
        int start = 1;
        String format = "decimal", template;
    }

    /** Flatten the document into paragraphs, tables and lazy image references in reading order. */
    private static final class Document extends Handler {
        final Parts parts;
        final ZipFile zip;
        final JSONArray blocks = new JSONArray();
        final List<JSONObject> pictures = new ArrayList<>();
        final StringBuilder cell = new StringBuilder();
        JSONArray rows, row;
        Paragraph p;
        boolean hasBody, body, limited, text;
        int flags, script, cells, runCount, chars, images, mediaBytes;
        int budget = 3 * MB - 1024;
        String alt = "";

        Document(Parts parts, ZipFile zip) { this.parts = parts; this.zip = zip; }

        private void add(JSONObject block) {
            budget -= block.toString().getBytes(UTF8).length + 1;
            require(budget >= 0 && blocks.length() < 12000, 413, LARGE);
            blocks.put(block);
        }

        private void append(String value) {
            if (p == null || (flags & HIDDEN) != 0 || value.isEmpty()) return;
            chars += value.length();
            require(chars <= 1200000, 413, LARGE);
            if (row == null && p.last != (flags | script)) {
                p.last = flags | script;
                p.starts.add(p.text.length());
                p.styles.add(p.last);
                require(++runCount <= 40000, 413, LARGE);
            }
            p.text.append(value);
        }

        @Override public void characters(char[] value, int at, int length) {
            if (text && skip == 0) append(new String(value, at, length));
        }

        private void picture(Attributes attrs, String key) {
            if ((flags & HIDDEN) != 0) return;
            String id = attrs.getValue(R, key);
            if (id == null) id = attrs.getValue(RS, key);
            String name = parts.images.get(id);
            ZipEntry file = name == null ? null : zip.getEntry(name);
            if (file == null || file.getSize() < 1 || file.getSize() > 6 * MB || images >= 32
                    || mediaBytes + file.getSize() > 32 * MB) {
                limited = true;
                append("（图片未显示）");
            } else {
                images++;
                mediaBytes += (int)file.getSize();
                pictures.add(json("image", name, "alt", alt));
            }
            alt = "";
        }

        @Override void start(String ns, String n, Attributes a) {
            if (depth == 1) require(word(ns) && n.equals("document"), 415, INVALID);
            if (depth == 2 && word(ns) && n.equals("body")) { hasBody = body = true; return; }
            if (!body) return;
            if (MC.equals(ns) && "Fallback".equals(n)) { ignore(); return; }
            if (word(ns)) {
                switch (n) {
                    case "del": case "moveFrom": case "pPrChange": case "rPrChange":
                    case "txbxContent": case "object": case "altChunk":
                        if (n.equals("object") || n.equals("altChunk") || n.equals("txbxContent")) limited = true;
                        ignore(); return;
                    case "tbl":
                        if (rows != null || p != null) { limited = true; ignore(); return; }
                        rows = new JSONArray(); return;
                    case "tr":
                        if (rows != null) { require(rows.length() < 4000, 413, LARGE); row = new JSONArray(); }
                        return;
                    case "tc":
                        require(++cells <= 16000, 413, LARGE);
                        cell.setLength(0); return;
                    case "p":
                        if (p != null) { ignore(); return; }
                        p = new Paragraph(); alt = ""; flags = script = 0; return;
                }
                if (p == null) return;
                String v = attr(a, "val");
                boolean on = !("0".equals(v) || "false".equals(v) || "off".equals(v) || "none".equals(v));
                switch (n) {
                    case "pStyle": p.style = v; break;
                    case "outlineLvl": p.level = number(v, 9) + 1; break;
                    case "jc":
                        if ("center".equals(v)) p.align = "center";
                        if ("right".equals(v) || "end".equals(v)) p.align = "right";
                        break;
                    case "numId": p.list = v; break;
                    case "ilvl": p.indent = Math.min(8, Math.max(0, number(v, 0))); break;
                    case "r": flags = 0; break;
                    case "b": case "bCs": if (on) flags |= BOLD; break;
                    case "i": case "iCs": if (on) flags |= ITALIC; break;
                    case "u": if (on) flags |= UNDERLINE; break;
                    case "vanish": case "webHidden": if (on) flags |= HIDDEN; break;
                    case "vertAlign":
                        if ("superscript".equals(v)) flags |= SUP;
                        if ("subscript".equals(v)) flags |= SUB;
                        break;
                    case "t": text = true; break;
                    case "tab": case "ptab": append("\t"); break;
                    case "br": case "cr": append("\n"); break;
                    case "noBreakHyphen": append("‑"); break;
                    case "drawing": case "pict": alt = ""; break;
                }
            } else if (p != null) {
                if (M.equals(ns) || MS.equals(ns)) {
                    // Keep editable-equation text readable, without executing any embedded object.
                    switch (n) {
                        case "t": text = true; break;
                        case "f": append("("); break;
                        case "den": append(")/("); break;
                        case "rad": append("√("); break;
                        case "sub": script = SUB; break;
                        case "sup": script = SUP; break;
                    }
                } else if ("docPr".equals(n) || "cNvPr".equals(n)) {
                    String label = a.getValue("descr");
                    if (label == null) label = a.getValue("title");
                    if (label != null && label.length() <= 256) alt = label;
                } else if (n.equals("blip") && (ns.equals("http://schemas.openxmlformats.org/drawingml/2006/main")
                        || ns.equals("http://purl.oclc.org/ooxml/drawingml/main"))) picture(a, "embed");
                else if (n.equals("imagedata") && ns.equals("urn:schemas-microsoft-com:vml")) picture(a, "id");
            }
        }

        @Override void end(String ns, String n) {
            if (!body) return;
            if (M.equals(ns) || MS.equals(ns)) {
                switch (n) {
                    case "t": text = false; break;
                    case "r": flags = 0; break;
                    case "f": case "rad": append(")"); break;
                    case "sub": case "sup": script = 0; break;
                }
            }
            if (!word(ns)) return;
            switch (n) {
                case "body": body = false; break;
                case "r": flags = 0; break;
                case "t": text = false; break;
                case "p":
                    if (p != null && p.text.length() > 0) {
                        String prefix = parts.prefix(p.list, p.indent, p.style);
                        if (row != null) {
                            if (cell.length() > 0) cell.append('\n');
                            cell.append(prefix).append(p.text);
                        } else add(p.toJson(prefix, parts));
                    }
                    if (rows == null) flushPictures();
                    p = null;
                    break;
                case "tc":
                    if (row != null) { require(row.length() < 256, 413, LARGE); row.put(cell.toString()); }
                    cell.setLength(0); break;
                case "tr":
                    if (rows != null && row != null && row.length() > 0) rows.put(row);
                    row = null; break;
                case "tbl":
                    if (rows != null && rows.length() > 0) add(json("rows", rows));
                    rows = null; row = null; flushPictures(); break;
            }
        }

        private void flushPictures() {
            for (JSONObject image : pictures) add(image);
            pictures.clear();
        }
    }

    private static final class Paragraph {
        int level, indent, last = -1;
        String align, style = "", list = "";
        final StringBuilder text = new StringBuilder();
        final List<Integer> starts = new ArrayList<>(), styles = new ArrayList<>();
        JSONObject toJson(String prefix, Parts parts) {
            int heading = level != 0 ? level : parts.level(style);
            JSONObject block = json("text", prefix + text);
            try {
                if (heading >= 1 && heading <= 6) block.put("level", heading);
                if (align != null) block.put("align", align);
                if (starts.size() > 1 || (starts.size() == 1 && last != 0)) {
                    JSONArray runs = new JSONArray();
                    if (!prefix.isEmpty()) runs.put(json("text", prefix));
                    for (int i = 0; i < starts.size(); i++) {
                        int next = i + 1 < starts.size() ? starts.get(i+1) : text.length();
                        JSONObject run = json("text", text.substring(starts.get(i), next));
                        int flags = styles.get(i);
                        if ((flags & BOLD) != 0) run.put("bold", true);
                        if ((flags & ITALIC) != 0) run.put("italic", true);
                        if ((flags & UNDERLINE) != 0) run.put("underline", true);
                        if ((flags & (SUP | SUB)) != 0) run.put("script", (flags & SUP) != 0 ? "super" : "sub");
                        runs.put(run);
                    }
                    block.put("runs", runs);
                }
            } catch (JSONException e) { throw new Problem(415, INVALID); }
            return block;
        }
    }

    private static boolean media(String name) {
        return name != null && name.length() <= 250 && name.startsWith("word/media/")
                && !name.contains("..") && name.substring(11).matches("(?i)[\\p{L}\\p{M}\\p{N} _.()-]+\\.(png|jpg|jpeg|gif|webp)");
    }

    static byte[] image(Path path, String entry) throws Exception {
        require(media(entry), 415, BAD_IMAGE);
        try (ZipFile zip = open(path)) {
            ZipEntry part = zip.getEntry(entry);
            require(part != null && part.getSize() >= 10 && part.getSize() <= 6 * MB, 415, BAD_IMAGE);
            byte[] bytes = contents(zip, part, 6 * MB);
            checkImage(bytes, entry.toLowerCase(Locale.ROOT));
            return bytes;
        } catch (Exception e) { throw new Problem(415, BAD_IMAGE); }
    }

    private static int little(byte[] b, int at, int count) {
        int n = 0;
        while (count > 0) n = (n << 8) | (b[at + --count] & 255);
        return n;
    }
    private static int big(byte[] b, int at, int count) {
        int n = 0;
        while (count-- > 0) n = (n << 8) | (b[at++] & 255);
        return n;
    }

    // Bound the decoded dimensions before handing a compressed raster to the view.
    private static void checkImage(byte[] b, String name) {
        int w = 0, h = 0;
        if (name.endsWith(".png") && b.length >= 33 && big(b,0,4) == 0x89504e47 && big(b,4,4) == 0x0d0a1a0a
                && big(b,8,4) == 13 && big(b,12,4) == 0x49484452) {
            w = big(b,16,4); h = big(b,20,4);
        } else if (name.endsWith(".gif") && b.length >= 13 && big(b,0,4) == 0x47494638
                && (big(b,4,2) == 0x3761 || big(b,4,2) == 0x3961)) {
            w = little(b,6,2); h = little(b,8,2);
        } else if (name.endsWith(".webp") && b.length >= 30 && big(b,0,4) == 0x52494646
                && little(b,4,4) == b.length - 8 && big(b,8,4) == 0x57454250) {
            switch (big(b,12,4)) {
                case 0x56503858: // VP8X
                    w = little(b,24,3) + 1; h = little(b,27,3) + 1; break;
                case 0x5650384c: // VP8L
                    if (b[20] == 0x2f) {
                        int dimensions = little(b,21,4);
                        w = 1 + (dimensions & 0x3fff); h = 1 + ((dimensions >> 14) & 0x3fff);
                    }
                    break;
                case 0x56503820: // VP8
                    if (big(b,23,3) == 0x9d012a) { w = little(b,26,2) & 0x3fff; h = little(b,28,2) & 0x3fff; }
                    break;
            }
        } else if ((name.endsWith(".jpg") || name.endsWith(".jpeg")) && big(b,0,2) == 0xffd8) {
            for (int at = 2; at + 4 <= b.length && b[at] == -1;) {
                while (at < b.length && b[at] == -1) at++;
                if (at + 3 > b.length) break;
                int marker = b[at++] & 255;
                if (marker == 0xda || marker == 0xd9) break;
                int len = big(b,at,2);
                if (len < 2 || len > b.length - at) break;
                if (marker >= 0xc0 && marker <= 0xcf && marker != 0xc4 && marker != 0xc8 && marker != 0xcc) {
                    if (len >= 8) { h = big(b,at+3,2); w = big(b,at+5,2); }
                    break;
                }
                at += len;
            }
        }
        require(w > 0 && h > 0 && w <= 8192 && h <= 8192 && (long)w * h <= 12000000, 415, BAD_IMAGE);
    }
    private DocxReader() {}
}
