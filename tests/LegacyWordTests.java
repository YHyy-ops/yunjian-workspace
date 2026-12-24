package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.CoreTests.*;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.Arrays;

/** Synthetic CFB fixtures with an active piece table. No documents from real repositories. */
final class LegacyWordTests {
    private static final int FAT = 512, DIR = 1024, DOC = 1536, TABLE = DOC+4096;
    private static final String WIDE = "云笺旧版文档\r第一章  简介\r离线阅读，保留中文。\r"
            + "\u0013 HYPERLINK \"https://example.org\"\u0014链接文字\u0015\r"
            + "姓名\7日期\7\7已删除已隐藏";
    private static final String ANSI = "Word 97 \u2013 2003\r";
    private static final String EXTRA = "HEADER";

    private static void entry(ByteBuffer b, int i, String name, int first, int length) {
        int pos = DIR+128*i;
        byte[] label = (name+'\0').getBytes(StandardCharsets.UTF_16LE);
        b.position(pos);
        b.put(label).putShort(pos+64,(short)label.length).put(pos+66,(byte)(i == 0 ? 5 : 2));
        b.put(pos+67,(byte)1).putInt(pos+68,-1).putInt(pos+72,-1).putInt(pos+76,-1);
        b.putInt(pos+116,first).putInt(pos+120,length);
    }

    static byte[] sample() {
        ByteBuffer b = ByteBuffer.allocate(TABLE+4096).order(ByteOrder.LITTLE_ENDIAN);
        b.putLong(0xe11ab1a1e011cfd0L);
        b.putShort(24,(short)62).putShort(26,(short)3).putShort(28,(short)0xfffe)
                .putShort(30,(short)9).putShort(32,(short)6);
        b.putInt(44,1).putInt(48,1).putInt(56,4096).putInt(60,-2).putInt(68,-2).putInt(76,0);
        Arrays.fill(b.array(),80,DIR,(byte)0xff);
        b.putInt(FAT,-3).putInt(FAT+4,-2);
        for (int s = 2; s < 18; s++) b.putInt(FAT+4*s, s==9 || s==17 ? -2 : s+1);
        entry(b,0,"Root Entry",-2,0);
        entry(b,1,"WordDocument",2,4096);
        entry(b,2,"1Table",10,4096);
        b.putInt(DIR+76,1).putInt(DIR+128+68,2).put(DIR+256+67,(byte)0);

        int n = WIDE.length(), body = n + ANSI.length(), total = body + EXTRA.length();
        int second = 2048+2*n, end = second + total-n;
        b.putShort(DOC,(short)0xa5ec).putShort(DOC+2,(short)0xc1).putShort(DOC+10,(short)0x1204);
        b.putInt(DOC+24,2048).putInt(DOC+28,end).putShort(DOC+32,(short)14)
                .putShort(DOC+62,(short)22).putInt(DOC+64,4096).putInt(DOC+76,body)
                .putInt(DOC+84,EXTRA.length()).putShort(DOC+152,(short)93);
        b.putInt(DOC+250,64).putInt(DOC+254,12).putInt(DOC+418,0).putInt(DOC+422,33);
        b.position(DOC+2048);
        b.put(WIDE.getBytes(StandardCharsets.UTF_16LE));
        b.put((ANSI+EXTRA).getBytes(Charset.forName("windows-1252")));
        b.put("OLD BYTES".getBytes(StandardCharsets.US_ASCII));
        b.position(TABLE);
        b.put((byte)2).putInt(28).putInt(0).putInt(n).putInt(total);
        b.putShort((short)0).putInt(2048).putShort((short)0);
        b.putShort((short)0).putInt(0x40000000 | (2*second)).putShort((short)0);
        b.putInt(TABLE+64,2048).putInt(TABLE+68,end).putInt(TABLE+72,6);
        int page = DOC+6*512;
        b.position(page);
        b.putInt(2048).putInt(second-12).putInt(second-6).putInt(second).putInt(end);
        b.put((byte)0).put((byte)150).put((byte)160).put((byte)0);
        b.put(page+511,(byte)4);
        b.position(page+300); b.put((byte)3).putShort((short)0x0800).put((byte)1);
        b.position(page+320); b.put((byte)3).putShort((short)0x083c).put((byte)1);
        return b.array();
    }

    // A short 0Table stream stored in two 64-byte mini sectors, out of physical order.
    private static byte[] miniSample() {
        byte[] data = sample();
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        entry(b,0,"Root Entry",10,128);
        b.putInt(DIR+76,1);
        entry(b,2,"0Table",1,76);
        b.putShort(DOC+10,(short)0x1004);
        System.arraycopy(data,TABLE,data,TABLE+128,64);
        System.arraycopy(data,TABLE+64,data,TABLE,64);
        System.arraycopy(data,TABLE+128,data,TABLE+64,64);
        b.putInt(60,11).putInt(64,1);
        b.putInt(FAT+40,-2).putInt(FAT+44,-2);
        Arrays.fill(data,TABLE+512,TABLE+1024,(byte)0xff);
        b.putInt(TABLE+512,-2).putInt(TABLE+516,0);
        return data;
    }

    private static void fails(Path p, byte[] raw, int at, int value, int status, String why) throws Exception {
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).putInt(at,value);
        Files.write(p,raw);
        reject(() -> LegacyWord.read(p),status,why);
    }

    static void run() throws Exception {
        Path p = base.resolve("legacy.DOC");
        byte[] test = sample();
        Files.write(p,test);
        String text = LegacyWord.read(p);
        check(text.equals("云笺旧版文档\n第一章  简介\n离线阅读，保留中文。\n链接文字\n姓名\t日期\nWord 97 – 2003"),
                "DOC body only, UTF-16, compressed text, fields, table cells and suppressed runs");
        check(Arrays.equals(test,Files.readAllBytes(p)), "DOC preview leaves original bytes unchanged");
        Files.write(p,miniSample());
        check(text.equals(LegacyWord.read(p)), "DOC mini stream and alternate table");
        fails(p,sample(),DOC+10,0x1304,415,"encrypted DOC rejected");
        fails(p,sample(),FAT+4,1,415,"recursive DOC directory rejected");
        fails(p,sample(),FAT+8,2,415,"cyclic DOC sector chain rejected");
        fails(p,miniSample(),TABLE+516,1,415,"cyclic DOC mini sector chain rejected");
        fails(p,sample(),DOC+76,Integer.MAX_VALUE,413,"unbounded DOC character count rejected");
        fails(p,sample(),TABLE+19,Integer.MAX_VALUE,415,"DOC out-of-range text piece rejected");
        fails(p,sample(),TABLE+72,99999,415,"DOC out-of-range format page rejected");
        fails(p,sample(),DIR+128+68,1,415,"DOC directory tree loop rejected");
        fails(p,sample(),DOC+422,1024*1024*8,413,"oversized DOC piece table rejected");
        Files.write(p,new byte[14]);
        reject(() -> LegacyWord.read(p),415,"truncated DOC rejected");
    }
}
