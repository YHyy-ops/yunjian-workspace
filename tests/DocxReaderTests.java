package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;
import static io.github.yhyyops.yunjian.CoreTests.check;
import static io.github.yhyyops.yunjian.CoreTests.reject;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** A synthetic DOCX fixture used on the JVM, on Android, and in the UI tests. */
final class DocxReaderTests {
    private static final String OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/";
    private static final String REL = OFFICE + "relationships";
    private static final String OPC = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String MEDIA = "word/media/line.png";
    private static final String DOC = "word/document.xml";
    private static final String RELS = "word/_rels/document.xml.rels";
    private static final String DRAWING = "<w:r><w:drawing><wp:inline><wp:extent cx='3429000' cy='685800'/>"
            + "<wp:docPr id='1' name='折线图' descr='上午温度变化'/><a:graphic><a:graphicData "
            + "uri='http://schemas.openxmlformats.org/drawingml/2006/picture'><pic:pic>"
            + "<pic:nvPicPr><pic:cNvPr id='0' name='折线图'/><pic:cNvPicPr/></pic:nvPicPr>"
            + "<pic:blipFill><a:blip r:embed='photo'/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>"
            + "<pic:spPr><a:xfrm><a:off x='0' y='0'/><a:ext cx='3429000' cy='685800'/></a:xfrm>"
            + "<a:prstGeom prst='rect'><a:avLst/></a:prstGeom></pic:spPr></pic:pic>"
            + "</a:graphicData></a:graphic></wp:inline></w:drawing></w:r>";
    // Small indexed PNG containing a synthetic temperature plot.
    private static final byte[] CHART = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAWgAAABICAMAAADs4J9lAAAAD1BMVEX3+f/r7/vb5f9EXNn////+im5IAAABtklEQVR42u3a"
            + "4W6DMAxG0RLz/s88ITENRsLskMRhvt+vIlmqdKAmdfJZyJB8jjlf3YXKR5WgAA00lUADDTQoQANNJdBAAw0K0EBHqxSgR1TK"
            + "lppbwqTYFlnXVXSVW5hHWyvlOxu0LlslfLrOW+DTQwvQ5c6bVUt7The34YnOQeef0zxg0uXmtRkV+ldDSK0irGQvTXiDTs3z"
            + "bj7LSnbRrCPE0nlfD63nu3nJqL/92iY6ME8KbVw26W7MojHulwmhpQpa/gJf/JCnhDa9jg5Sl3tQ7vujjWeEFiuCZO2v4PtH"
            + "cUGeDfoHoAVDuckkj0wD3c3gBJ3cMgl09yet09+QOmi3ue6A37Nfz9jjfz56FIErs3vrcH/QQkDHUXaFDsXsBh1MuQm0fSIs"
            + "8ZifQ9vPNkRUbgGtngj7jRn+AbRUjDRTArp2h80AnRLQ1gGQcYfNfdrwLuj6HTYJ3Dds0I9fZoGZ1dCxVww9oQXjEfPo/Twv"
            + "xu2Sn0e777AFaR3+O2xRenTwNe9AaHrGsFUHNGOgkQEaaAI00EAToIEmQAMdEfp4ZhmZximdj0aG1gE0ARpooAnQb4f+AsWR"
            + "edC282BGAAAAAElFTkSuQmCC");

    private static String document(String body) {
        return "<w:document xmlns:w='" + W + "' xmlns:r='" + REL + "' xmlns:m='" + OFFICE + "math'"
             + " xmlns:a='http://schemas.openxmlformats.org/drawingml/2006/main'"
             + " xmlns:pic='http://schemas.openxmlformats.org/drawingml/2006/picture'"
             + " xmlns:wp='http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing'>"
             + "<w:body>" + body + "</w:body></w:document>";
    }
    private static byte[] zip(Object... pairs) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (int i = 0; i < pairs.length; i += 2) {
                zip.putNextEntry(new ZipEntry((String)pairs[i]));
                Object value = pairs[i+1];
                zip.write(value instanceof String ? ((String)value).getBytes(UTF8) : (byte[])value);
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
    private static String paragraph(String style, String title) {
        return "<w:p><w:pPr><w:pStyle w:val='" + style + "'/></w:pPr><w:r><w:t>" + title + "</w:t></w:r></w:p>";
    }
    private static String row(String... cells) {
        StringBuilder content = new StringBuilder("<w:tr>");
        for (String cell : cells) content.append("<w:tc>").append(paragraph("Normal",cell)).append("</w:tc>");
        return content.append("</w:tr>").toString();
    }

    static byte[] sample() throws IOException {
        String ooxml = "application/vnd.openxmlformats-officedocument.wordprocessingml.";
        return zip("[Content_Types].xml",
                "<Types xmlns='http://schemas.openxmlformats.org/package/2006/content-types'>"
                + "<Default Extension='xml' ContentType='application/xml'/>"
                + "<Default Extension='rels' ContentType='application/vnd.openxmlformats-package.relationships+xml'/>"
                + "<Default Extension='png' ContentType='image/png'/>"
                + "<Override PartName='/word/document.xml' ContentType='" + ooxml + "document.main+xml'/>"
                + "<Override PartName='/word/styles.xml' ContentType='" + ooxml + "styles+xml'/></Types>",
                "_rels/.rels", "<Relationships xmlns='" + OPC + "'><Relationship Id='main' Type='" + REL
                + "/officeDocument' Target='word/document.xml'/></Relationships>",
                RELS, "<Relationships xmlns='" + OPC + "'><Relationship Id='photo' Type='" + REL + "/image' Target='media/line.png'/>"
                + "<Relationship Id='style' Type='" + REL + "/styles' Target='styles.xml'/></Relationships>",
                "word/styles.xml", "<w:styles xmlns:w='" + W + "'>"
                + "<w:style w:type='paragraph' w:styleId='Normal'><w:name w:val='Normal'/></w:style>"
                + "<w:style w:type='paragraph' w:styleId='topic'><w:name w:val='标题 1'/></w:style>"
                + "<w:style w:type='paragraph' w:styleId='secondary'><w:name w:val='Heading 2'/></w:style></w:styles>",
                DOC, document("<w:p><w:pPr><w:jc w:val='center'/></w:pPr><w:r><w:rPr><w:b/></w:rPr>"
                + "<w:t>云笺文档示例</w:t></w:r></w:p>"
                + paragraph("topic", "观察记录")
                + "<w:p><w:r><w:t>上午九点，在湖岸选取三个样点，记录</w:t></w:r>"
                + "<w:r><w:rPr><w:b/></w:rPr><w:t>水面温度</w:t></w:r><w:r><w:t>与风向。每隔十五分钟读取一次仪表。</w:t></w:r></w:p>"
                + paragraph("Normal", "随着云层散开，向阳岸边的温度逐渐上升，树荫下的变化较小。")
                + paragraph("secondary", "测量结果")
                + "<w:tbl><w:tblGrid><w:gridCol w:w='2500'/><w:gridCol w:w='2500'/><w:gridCol w:w='2500'/></w:tblGrid>"
                + row("采样时间","水温","风向") + row("09:00","18.2 °C","东南") + row("10:00","20.7 °C","东南")
                + row("11:00","21.4 °C","南") + "</w:tbl><w:p>" + DRAWING + "</w:p>"
                + "<w:p><w:pPr><w:jc w:val='center'/></w:pPr><w:r><w:rPr><w:i/></w:rPr>"
                + "<w:t>图 1　向阳岸边的水温变化</w:t></w:r></w:p>"), MEDIA, CHART);
    }

    static void run() throws Exception {
        Path doc = CoreTests.base.resolve("docx-reader.docx");
        byte[] original = sample();
        Files.write(doc, original);
        JSONObject parsed = DocxReader.read(doc);
        JSONArray blocks = parsed.getJSONArray("blocks");
        check(blocks.length() == 8 && !parsed.optBoolean("limited")
                && blocks.getJSONObject(0).getString("text").equals("云笺文档示例")
                && blocks.getJSONObject(0).getString("align").equals("center"), "DOCX paragraph order, alignment, Chinese");
        check(blocks.getJSONObject(1).getInt("level") == 1 && blocks.getJSONObject(4).getInt("level") == 2,
                "DOCX localized and English styles");
        JSONArray runs = blocks.getJSONObject(2).getJSONArray("runs");
        check(runs.length() == 3 && runs.getJSONObject(1).getBoolean("bold")
                && runs.getJSONObject(1).getString("text").equals("水面温度")
                && blocks.getJSONObject(7).getJSONArray("runs").getJSONObject(0).getBoolean("italic"), "DOCX formatted spans");
        check(blocks.getJSONObject(5).getJSONArray("rows").getJSONArray(1).getString(1).equals("18.2 °C"),
                "DOCX table structure");
        JSONObject image = blocks.getJSONObject(6);
        check(image.getString("image").equals(MEDIA) && image.getString("alt").equals("上午温度变化")
                && Arrays.equals(DocxReader.image(doc, MEDIA), CHART)
                && Arrays.equals(Files.readAllBytes(doc), original), "DOCX embedded PNG, alt text, unmodified file");
        for (String entry : new String[] {"word/document.xml", "word/media/../line.png", "https://invalid/line.png",
                "word/media/image.svg", "word/media/line.png?item=1"}) {
            reject(() -> DocxReader.image(doc, entry), 415, "DOCX forbids non-media and external paths");
        }
        byte[] large = CHART.clone();
        large[17] = 127;
        Files.write(doc, zip(MEDIA, large, "word/media/mismatch.jpg", CHART));
        reject(() -> DocxReader.image(doc, MEDIA), 415, "DOCX decoded picture limit");
        reject(() -> DocxReader.image(doc, "word/media/mismatch.jpg"), 415, "DOCX picture signature mismatch");
        Files.write(doc, zip(DOC, document("<w:p>" + DRAWING + "</w:p>"), MEDIA, CHART, RELS,
                "<Relationships xmlns='" + OPC + "'><Relationship Id='photo' Type='" + REL
                + "/image' Target='https://invalid/line.png' TargetMode='External'/></Relationships>"));
        parsed = DocxReader.read(doc);
        check(parsed.getBoolean("limited") && !parsed.toString().contains("invalid")
                && !parsed.getJSONArray("blocks").getJSONObject(0).has("image"), "DOCX never follows external media");
        Files.write(doc, zip(DOC, document("<w:p><w:pPr><w:numPr><w:numId w:val='7'/></w:numPr></w:pPr>"
                + "<w:r><w:t>甲</w:t><w:tab/><w:t>乙</w:t><w:br/><w:instrText>hidden</w:instrText></w:r>"
                + "<w:del><w:r><w:t>old</w:t></w:r></w:del><w:r><w:rPr><w:vanish/></w:rPr><w:t>hidden</w:t></w:r>"
                + "<m:oMath><m:f><m:num><m:r><m:t>a</m:t></m:r></m:num>"
                + "<m:den><m:r><m:t>b</m:t></m:r></m:den></m:f></m:oMath></w:p>" + paragraph("ListStyle","继续")),
                "word/styles.xml", "<w:styles xmlns:w='" + W + "'><w:style w:styleId='ListStyle'>"
                + "<w:pPr><w:numPr><w:numId w:val='7'/></w:numPr></w:pPr></w:style></w:styles>",
                "word/numbering.xml","<w:numbering xmlns:w='" + W + "'><w:abstractNum w:abstractNumId='1'>"
                + "<w:lvl w:ilvl='0'><w:numFmt w:val='decimal'/><w:lvlText w:val='%1.'/></w:lvl></w:abstractNum>"
                + "<w:num w:numId='7'><w:abstractNumId w:val='1'/></w:num></w:numbering>"));
        blocks = DocxReader.read(doc).getJSONArray("blocks");
        check(blocks.getJSONObject(1).getString("text").equals("2. 继续"), "DOCX paragraph style inherits list numbering");
        check(blocks.getJSONObject(0).getString("text").equals("1. 甲\t乙\n(a)/(b)"),
                "DOCX numbering, breaks, omitted field instructions and linear equation");
        String xml = document(paragraph("heading3","严格格式")).replace(W,"http://purl.oclc.org/ooxml/wordprocessingml/main");
        Files.write(doc, zip(DOC, xml.getBytes(java.nio.charset.StandardCharsets.UTF_16)));
        check(DocxReader.read(doc).getJSONArray("blocks").getJSONObject(0).getInt("level") == 3, "DOCX UTF-16 and strict namespace");
        String dtd = "<!DOCTYPE w:document [<!ENTITY bad SYSTEM 'file:///invalid'>]>" + document(paragraph("Normal","&bad;"));
        for (Object invalid : new Object[] {dtd, dtd.getBytes(java.nio.charset.StandardCharsets.UTF_16),
                "<w:document", "<foo/>", document("<w:p><w:r><w:t>body</w:t></w:r></w:p>") + "!"}) {
            Files.write(doc, zip(DOC, invalid));
            reject(() -> DocxReader.read(doc), 415, "DOCX rejects DTDs, malformed XML and non-Word roots");
        }
        Files.write(doc, zip("word/styles.xml",new byte[2 * 1024 * 1024 + 1], DOC, document("")));
        reject(() -> DocxReader.read(doc), 413, "DOCX XML decompression limit");
        Files.write(doc, new byte[128]);
        reject(() -> DocxReader.read(doc), 415, "DOCX invalid container");
    }

    private DocxReaderTests() {}
}
