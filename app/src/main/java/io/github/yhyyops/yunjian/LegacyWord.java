package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

/**
 * Read only the active main story of binary Word 97–2003 documents (MS-CFB, MS-DOC).
 * Never scan unallocated bytes for text. In particular, fast saves can leave old versions
 * of a paragraph in the file. Only the current piece table determines what we read.
 */
final class LegacyWord {
    private static final String INVALID = "Word 文档结构不完整或格式不受支持，请导出后用 Word 或 WPS 打开";
    private static final String LIMIT = "Word 文档内容过大或过于复杂，请导出后用 Word 或 WPS 打开";
    private static final String PASSWORD = "此 Word 文档已加密，请导出后用 Word 或 WPS 打开";
    private static final int MAX_FILE = 64 * 1024 * 1024, MAX_CHARS = 1_000_000;
    private static final Charset ANSI = Charset.forName("windows-1252");
    private static final byte[] MAGIC = {(byte)0xd0, (byte)0xcf, 0x11, (byte)0xe0,
            (byte)0xa1, (byte)0xb1, 0x1a, (byte)0xe1};

    private static void valid(boolean b) { require(b, 415, INVALID); }
    private static int u16(byte[] b, int i) {
        valid(i >= 0 && i <= b.length - 2);
        return (b[i] & 255) | ((b[i+1] & 255) << 8);
    }
    private static int i32(byte[] b, int i) { return u16(b, i) | (u16(b, i+2) << 16); }

    static String read(Path path) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(path.toFile(), "r")) {
            require(in.length() <= MAX_FILE, 413, LIMIT);
            return new LegacyWord().mainStory(new Compound(in));
        } catch (EOFException e) { throw new Problem(415, INVALID); }
    }

    /** A directory entry maps logical bytes to regular sectors or root mini-stream sectors. */
    private static final class Stream {
        final RandomAccessFile in;
        final int size, unit;
        final int[] offsets;
        Stream(RandomAccessFile in, int size, int unit, int[] offsets) {
            this.in = in; this.size = size; this.unit = unit; this.offsets = offsets;
        }
        byte[] get(int at, int length) throws IOException {
            valid(at >= 0 && length >= 0 && at <= size - length);
            byte[] out = new byte[length];
            for (int done = 0; done < length;) {
                int start = (at+done) % unit;
                int count = Math.min(unit-start, length-done);
                in.seek(offsets[(at+done) / unit] + start);
                in.readFully(out, done, count);
                done += count;
            }
            return out;
        }
    }

    /** Iterate only the root directory tree. Ignore embedded objects and VBA storages. */
    private static final class Compound {
        final RandomAccessFile in;
        final int unit, sectors;
        final int[] fat;
        final BitSet used = new BitSet();
        final Map<String,byte[]> entries = new HashMap<>();
        final byte[] header, root;
        int[] miniFat;
        Stream miniRoot;
        final BitSet miniUsed = new BitSet();

        Compound(RandomAccessFile in) throws IOException {
            this.in = in;
            header = new byte[512];
            in.readFully(header);
            valid(Arrays.equals(MAGIC, Arrays.copyOf(header, 8)) && u16(header,28) == 0xfffe);
            int major = u16(header,26), shift = u16(header,30);
            valid((major == 3 && shift == 9 || major == 4 && shift == 12)
                    && u16(header,32) == 6 && i32(header,56) == 4096);
            unit = 1 << shift;
            sectors = (int)(in.length()/unit)-1;
            int per = unit/4, numFat = i32(header,44), numDifat = i32(header,72);
            valid(sectors > 0 && numFat > 0 && numFat <= sectors && numFat <= sectors/per+2
                    && numFat*per >= sectors && numDifat >= 0 && numDifat <= sectors);
            fat = new int[sectors];
            int next = i32(header,68), idx = 76;
            byte[] ids = header;
            for (int f = 0; f < numFat; f++) {
                if (idx == (ids == header ? 512 : unit-4)) {
                    ids = sector(next);
                    next = i32(ids,unit-4);
                    idx = 0;
                }
                byte[] page = sector(i32(ids,idx));
                idx += 4;
                for (int j = 0; j < per && f*per+j < sectors; j++)
                    fat[f*per+j] = i32(page,4*j);
            }
            ByteArrayOutputStream dir = new ByteArrayOutputStream();
            for (int s = i32(header,48); s != -2; s = fat[s]) {
                require(dir.size() < 2 * 1024 * 1024, 413, LIMIT);
                dir.write(sector(s));
            }
            byte[] all = dir.toByteArray();
            valid(all.length >= 128 && all[66] == 5);
            root = Arrays.copyOf(all,128);
            BitSet seen = new BitSet();
            Deque<Integer> nodes = new ArrayDeque<>();
            nodes.push(i32(root,76));
            while (!nodes.isEmpty()) {
                int entry = nodes.pop();
                if (entry == -1) continue;
                valid(entry > 0 && entry < all.length/128 && !seen.get(entry));
                seen.set(entry);
                int p = entry*128;
                nodes.push(i32(all,p+68)); nodes.push(i32(all,p+72));
                if (all[p+66] != 2) continue;
                int length = u16(all,p+64);
                valid(length >= 2 && length <= 64 && (length & 1) == 0);
                String name = new String(all,p,length-2,StandardCharsets.UTF_16LE);
                if (name.equals("EncryptedPackage") || name.equals("EncryptionInfo"))
                    throw new Problem(415,PASSWORD);
                if (name.equals("WordDocument") || name.equals("0Table") || name.equals("1Table"))
                    valid(entries.put(name,Arrays.copyOfRange(all,p,p+128)) == null);
            }
        }

        private byte[] sector(int s) throws IOException {
            valid(s >= 0 && s < sectors && !used.get(s));
            used.set(s);
            byte[] page = new byte[unit];
            in.seek((long)(s+1)*unit);
            in.readFully(page);
            return page;
        }

        private Stream chain(int start, int size, boolean mini) {
            valid(size >= 0 && size <= sectors*unit);
            int step = mini ? 64 : unit;
            int[] table = mini ? miniFat : fat;
            BitSet claimed = mini ? miniUsed : used;
            int[] offsets = new int[(size+step-1)/step];
            int s = start;
            for (int k = 0; k < offsets.length; k++) {
                valid(s >= 0 && s < table.length && !claimed.get(s));
                claimed.set(s);
                if (mini) {
                    valid(s < miniRoot.size / 64);
                    offsets[k] = miniRoot.offsets[s*64/unit] + s*64%unit;
                } else offsets[k] = (s+1)*unit;
                s = table[s];
            }
            valid(s == -2);
            return new Stream(in,size,step,offsets);
        }

        Stream open(String name) throws IOException {
            byte[] entry = entries.get(name);
            valid(entry != null);
            int size = i32(entry,120);
            valid(size > 0);
            if (size < 4096 && miniFat == null) {
                int n = i32(header,64);
                valid(n > 0 && n <= sectors && n*unit <= MAX_FILE/16 + unit);
                Stream m = chain(i32(header,60),n*unit,false);
                byte[] raw = m.get(0,m.size);
                miniFat = new int[raw.length/4];
                for (int i = 0; i < miniFat.length; i++) miniFat[i] = i32(raw,4*i);
                miniRoot = chain(i32(root,116),i32(root,120),false);
            }
            return chain(i32(entry,116),size,size < 4096);
        }
    }

    // A character property group can mark a range as deleted, hidden or field-only.
    private static boolean hidden(byte[] data, int pos, int end) {
        valid(pos <= end && end <= data.length);
        while (pos < end) {
            int op = u16(data,pos);
            pos += 2;
            int n;
            switch (op >>> 13) {
                case 0: case 1: n = 1; break;
                case 2: case 4: case 5: n = 2; break;
                case 3: n = 4; break;
                case 6:
                    valid(pos < end);
                    n = data[pos++] & 255;
                    if (op == 0xd608 || op == 0xd606) {
                        valid(pos < end);
                        n += (data[pos++] & 255)*256 - 1;
                    }
                    break;
                default: n = 3;
            }
            valid(n >= 0 && pos+n <= end);
            if ((op == 0x0800 || op == 0x0802 || op == 0x083c || op == 0x0818)
                    && data[pos] != 0 && data[pos] != (byte)0x80) return true;
            pos += n;
        }
        return false;
    }

    private final BitSet suppressed = new BitSet();

    private void properties(Stream word, byte[] index) throws IOException {
        if (index.length == 0) return;
        valid(index.length % 8 == 4);
        int pages = (index.length-4)/8;
        require(pages <= 8192, 413, LIMIT);
        // Repeated FKP pointers/ranges in a malformed file must not amplify processing.
        long propertyBytes = 0, suppressedBytes = 0;
        for (int i = 0; i < pages; i++) {
            int page = i32(index,4*(pages+1+i)) & 0x3fffff;
            byte[] fkp = word.get(page*512,512);
            int runs = fkp[511] & 255;
            valid(runs <= 101);
            for (int r = 0; r < runs; r++) {
                int off = 2*(fkp[(runs+1)*4+r] & 255);
                if (off == 0) continue;
                int size = fkp[off] & 255;
                propertyBytes += size;
                require(propertyBytes <= 16 * 1024 * 1024,413,LIMIT);
                if (!hidden(fkp,off+1,off+1+size)) continue;
                int from = i32(fkp,4*r), to = i32(fkp,4*r+4);
                valid(from >= 0 && from <= to && to <= word.size);
                suppressedBytes += to-from;
                require(suppressedBytes <= MAX_FILE,413,LIMIT);
                suppressed.set(from,to);
            }
        }
    }

    private static byte[] tablePart(Stream table, byte[] fib, int base, int slot, int limit) throws IOException {
        int p = base + slot*8, length = i32(fib,p+4);
        require(length <= limit, 413, LIMIT);
        return length == 0 ? new byte[0] : table.get(i32(fib,p),length);
    }

    private String mainStory(Compound file) throws IOException {
        Stream word = file.open("WordDocument");
        byte[] fib = word.get(0,Math.min(1024,word.size));
        valid(u16(fib,0) == 0xa5ec && u16(fib,2) >= 0xc1);
        int flags = u16(fib,10);
        require((flags & 0x8100) == 0,415,PASSWORD);
        Stream table = file.open((flags & 0x200) != 0 ? "1Table" : "0Table");
        // FIB groups are length-prefixed. ccpText omits headers, footnotes and other stories.
        int longs = 34 + u16(fib,32)*2;
        valid(u16(fib,longs) >= 4);
        int count = i32(fib,longs+2+3*4);
        require(count <= MAX_CHARS,413,LIMIT);
        int fc = longs+4+u16(fib,longs)*4;
        valid(count >= 0 && u16(fib,fc-2) > 33);
        // FibRgFcLcb97 slots 12 and 33 are PlcfBteChpx and Clx respectively.
        properties(word,tablePart(table,fib,fc,12,8192*8+4));
        byte[] clx = tablePart(table,fib,fc,33,4*1024*1024);
        int p = 0, groups = 0;
        BitSet hidden = new BitSet();
        while (p < clx.length && clx[p] == 1) {
            int size = u16(clx,p+1);
            valid(groups < 32768);
            if (hidden(clx,p+3,p+3+size)) hidden.set(groups);
            groups++; p += 3+size;
        }
        valid(p < clx.length && clx[p] == 2);
        int bytes = i32(clx,p+1);
        p += 5;
        valid(bytes == clx.length-p && bytes >= 4 && bytes % 12 == 4 && i32(clx,p) == 0);
        // PlcPcd is a CP array followed by one 8-byte piece descriptor per interval.
        int pieces = (bytes-4)/12, pos = 0;
        require(pieces <= 65536,413,LIMIT);
        for (int i = 0; i < pieces && pos < count; i++) {
            int end = Math.min(i32(clx,p+4*(i+1)),count);
            valid(end > pos);
            int desc = p+4*(pieces+1)+8*i;
            int raw = i32(clx,desc+2), prm = u16(clx,desc+6);
            boolean compressed = (raw & 0x40000000) != 0;
            int start = compressed ? (raw & 0x3fffffff)/2 : raw;
            int stride = compressed ? 1 : 2;
            valid(raw >= 0 && start >= 0 && ((prm & 1) == 0 || (prm >>> 1) < groups));
            byte[] part = word.get(start,stride*(end-pos));
            String chars = new String(part,compressed ? ANSI : StandardCharsets.UTF_16LE);
            boolean hide = (prm & 1) != 0 && hidden.get(prm >>> 1);
            for (int j = 0; j < chars.length(); j++)
                accept(chars.charAt(j),hide || suppressed.get(start+stride*j));
            pos = end;
        }
        valid(pos == count);
        String result = out.toString().trim();
        require(!result.isEmpty(),415,"没有可预览的 Word 正文，请导出后用 Word 或 WPS 打开");
        return result;
    }

    private final StringBuilder out = new StringBuilder();
    private final boolean[] instructions = new boolean[64];
    private int depth, skipping;

    /** Fields can nest across piece boundaries. Show only their saved display values. */
    private void accept(char c, boolean hide) {
        if (c == 0x13) {
            require(depth < instructions.length,413,LIMIT);
            instructions[depth++] = true;
            skipping++;
        } else if (c == 0x14 || c == 0x15) {
            if (depth != 0 && instructions[depth-1]) {
                instructions[depth-1] = false;
                skipping--;
            }
            if (depth != 0 && c == 0x15) depth--;
        } else if (skipping == 0 && !hide) {
            if (c == 7) {
                int n = out.length();
                if (n > 0 && out.charAt(n-1) == '\t') out.setCharAt(n-1,'\n');
                else out.append('\t');
            } else if (c >= 10 && c <= 14) out.append('\n');
            else if (c == 30) out.append('\u2011');
            else if (c == 9 || c >= 32 && c != 0xffff && c != 0xfffc) out.append(c);
        }
    }
}
