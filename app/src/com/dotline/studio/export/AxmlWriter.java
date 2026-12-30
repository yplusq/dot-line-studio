package com.dotline.studio.export;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java Android Binary XML (AXML) serializer for simple resource XML files
 * such as res/xml/appfilter.xml and res/xml/drawable.xml.
 */
public class AxmlWriter {
    private static final int RES_XML_TYPE = 0x0003;
    private static final int RES_STRING_POOL_TYPE = 0x0001;
    private static final int RES_XML_START_ELEMENT_TYPE = 0x0102;
    private static final int RES_XML_END_ELEMENT_TYPE = 0x0103;
    private static final int RES_XML_CDATA_TYPE = 0x0104;
    private static final int TYPE_STRING = 0x03;

    private static class Node {
        final String name;
        final List<String[]> attrs = new ArrayList<>(); // {name, value}
        final List<Node> children = new ArrayList<>();
        String text;

        Node(String name) {
            this.name = name;
        }
    }

    private final List<String> pool = new ArrayList<>();
    private final Map<String, Integer> poolIndex = new LinkedHashMap<>();
    private Node root;

    public AxmlWriter() {}

    private int intern(String s) {
        if (s == null) return -1;
        Integer existing = poolIndex.get(s);
        if (existing != null) return existing;
        int idx = pool.size();
        pool.add(s);
        poolIndex.put(s, idx);
        return idx;
    }

    public static byte[] buildAppFilter(List<String[]> items, float scaleFactor) {
        AxmlWriter w = new AxmlWriter();
        Node r = new Node("resources");
        Node ib = new Node("iconback");
        ib.attrs.add(new String[]{"img1", "iconback"});
        r.children.add(ib);

        Node im = new Node("iconmask");
        im.attrs.add(new String[]{"img1", "iconmask"});
        r.children.add(im);

        Node iu = new Node("iconupon");
        iu.attrs.add(new String[]{"img1", "iconupon"});
        r.children.add(iu);

        Node sc = new Node("scale");
        sc.attrs.add(new String[]{"factor", String.format(java.util.Locale.US, "%.2f", scaleFactor)});
        r.children.add(sc);

        for (String[] pair : items) {
            Node item = new Node("item");
            item.attrs.add(new String[]{"component", pair[0]});
            item.attrs.add(new String[]{"drawable", pair[1]});
            r.children.add(item);
        }
        w.root = r;
        return w.encode();
    }

    public static byte[] buildDrawableXml(String categoryTitle, List<String> drawableNames) {
        AxmlWriter w = new AxmlWriter();
        Node r = new Node("resources");
        Node ver = new Node("version");
        ver.text = "1";
        r.children.add(ver);

        Node cat = new Node("category");
        cat.attrs.add(new String[]{"title", categoryTitle != null ? categoryTitle : "DotLine Generated"});
        r.children.add(cat);

        for (String name : drawableNames) {
            Node item = new Node("item");
            item.attrs.add(new String[]{"drawable", name});
            r.children.add(item);
        }
        w.root = r;
        return w.encode();
    }

    private void collectStrings(Node n) {
        intern(n.name);
        for (String[] attr : n.attrs) {
            intern(attr[0]);
            intern(attr[1]);
        }
        if (n.text != null) {
            intern(n.text);
        }
        for (Node ch : n.children) {
            collectStrings(ch);
        }
    }

    private byte[] encode() {
        collectStrings(root);
        byte[] stringPoolChunk = encodeStringPool();

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        int[] line = new int[]{1};
        writeNode(body, root, line);
        byte[] bodyBytes = body.toByteArray();

        int totalSize = 8 + stringPoolChunk.length + bodyBytes.length;
        ByteBuffer buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN);
        buf.putShort((short) RES_XML_TYPE);
        buf.putShort((short) 8);
        buf.putInt(totalSize);
        buf.put(stringPoolChunk);
        buf.put(bodyBytes);
        return buf.array();
    }

    private byte[] encodeStringPool() {
        int count = pool.size();
        ByteArrayOutputStream strs = new ByteArrayOutputStream();
        int[] offsets = new int[count];

        for (int i = 0; i < count; i++) {
            String s = pool.get(i);
            offsets[i] = strs.size();
            int len = s.length();
            // UTF-16LE encoding: uint16 length + chars + uint16 null terminator
            if (len >= 0x8000) {
                int high = 0x8000 | ((len >>> 16) & 0x7FFF);
                int low = len & 0xFFFF;
                writeU16(strs, high);
                writeU16(strs, low);
            } else {
                writeU16(strs, len);
            }
            byte[] utf16 = s.getBytes(StandardCharsets.UTF_16LE);
            strs.write(utf16, 0, utf16.length);
            writeU16(strs, 0);
        }
        while (strs.size() % 4 != 0) {
            strs.write(0);
        }
        byte[] strBytes = strs.toByteArray();

        int headerSize = 28;
        int stringsStart = headerSize + count * 4;
        int chunkSize = stringsStart + strBytes.length;

        ByteBuffer buf = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN);
        buf.putShort((short) RES_STRING_POOL_TYPE);
        buf.putShort((short) headerSize);
        buf.putInt(chunkSize);
        buf.putInt(count);
        buf.putInt(0); // styleCount
        buf.putInt(0); // flags: 0 = UTF-16
        buf.putInt(stringsStart);
        buf.putInt(0); // stylesStart
        for (int off : offsets) {
            buf.putInt(off);
        }
        buf.put(strBytes);
        return buf.array();
    }

    private void writeNode(ByteArrayOutputStream out, Node n, int[] line) {
        int startLine = ++line[0];
        int attrCount = n.attrs.size();
        int startSize = 36 + attrCount * 20;
        ByteBuffer sb = ByteBuffer.allocate(startSize).order(ByteOrder.LITTLE_ENDIAN);
        sb.putShort((short) RES_XML_START_ELEMENT_TYPE);
        sb.putShort((short) 16); // headerSize
        sb.putInt(startSize);
        sb.putInt(startLine);
        sb.putInt(-1); // comment
        sb.putInt(-1); // namespace
        sb.putInt(intern(n.name));
        sb.putShort((short) 20); // attributeStart
        sb.putShort((short) 20); // attributeSize
        sb.putShort((short) attrCount);
        sb.putShort((short) 0); // idIndex
        sb.putShort((short) 0); // classIndex
        sb.putShort((short) 0); // styleIndex

        for (String[] attr : n.attrs) {
            int valIdx = intern(attr[1]);
            sb.putInt(-1); // namespace
            sb.putInt(intern(attr[0]));
            sb.putInt(valIdx); // rawValue
            sb.putShort((short) 8); // typedValue.size
            sb.put((byte) 0);       // typedValue.res0
            sb.put((byte) TYPE_STRING);
            sb.putInt(valIdx);      // typedValue.data
        }
        byte[] sArr = sb.array();
        out.write(sArr, 0, sArr.length);

        if (n.text != null) {
            ByteBuffer cb = ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN);
            cb.putShort((short) RES_XML_CDATA_TYPE);
            cb.putShort((short) 16);
            cb.putInt(28);
            cb.putInt(startLine);
            cb.putInt(-1); // comment
            cb.putInt(intern(n.text));
            cb.putShort((short) 8);
            cb.put((byte) 0);
            cb.put((byte) 0);
            cb.putInt(0);
            byte[] cArr = cb.array();
            out.write(cArr, 0, cArr.length);
        }

        for (Node ch : n.children) {
            writeNode(out, ch, line);
        }

        ByteBuffer eb = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        eb.putShort((short) RES_XML_END_ELEMENT_TYPE);
        eb.putShort((short) 16);
        eb.putInt(24);
        eb.putInt(line[0]);
        eb.putInt(-1); // comment
        eb.putInt(-1); // namespace
        eb.putInt(intern(n.name));
        byte[] eArr = eb.array();
        out.write(eArr, 0, eArr.length);
    }

    private static void writeU16(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
    }
}
