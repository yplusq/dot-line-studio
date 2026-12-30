import com.dotline.studio.export.AlignedZipWriter;
import com.dotline.studio.export.ApkV2Signer;
import com.dotline.studio.export.AxmlWriter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class TestApkBuilder {
    public static void main(String[] args) throws Exception {
        File tpl = new File(args[0]);
        File out = new File(args[1]);
        File keyStore = new File("/tmp/test_dotline_key.bin");

        List<String[]> items = new ArrayList<>();
        items.add(new String[]{"ComponentInfo{com.whatsapp/com.whatsapp.Main}", "ic_000"});
        items.add(new String[]{"ComponentInfo{com.facebook.katana/com.facebook.katana.LoginActivity}", "ic_001"});
        items.add(new String[]{"ComponentInfo{com.amazon.mShop.android.shopping/com.amazon.mShop.home.HomeActivity}", "ic_002"});

        byte[] appfilterAxml = AxmlWriter.buildAppFilter(items, 0.78f);
        byte[] drawableAxml = AxmlWriter.buildDrawableXml("DotLine Test Pack",
                Arrays.asList("ic_000", "ic_001", "ic_002"));

        AlignedZipWriter zw = new AlignedZipWriter();
        try (ZipFile zf = new ZipFile(tpl)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String name = e.getName();
                byte[] data;
                if (name.equals("res/xml/appfilter.xml")) {
                    data = appfilterAxml;
                } else if (name.equals("res/xml/drawable.xml")) {
                    data = drawableAxml;
                } else {
                    try (InputStream is = zf.getInputStream(e)) {
                        data = readAll(is);
                    }
                }
                boolean store = name.equals("resources.arsc") || name.endsWith(".png")
                        || name.endsWith(".dex");
                zw.addEntry(name, data, store, 4);
            }
        }

        AlignedZipWriter.Sections sections = zw.finish();
        ApkV2Signer.SigningIdentity id = ApkV2Signer.loadOrCreateIdentity(keyStore);
        try (FileOutputStream fos = new FileOutputStream(out)) {
            ApkV2Signer.signAndWrite(sections, id, fos);
        }
        System.out.println("Wrote signed APK: " + out.getAbsolutePath() + " (" + out.length() + " bytes)");
    }

    private static byte[] readAll(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) >= 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }
}
