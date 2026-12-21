package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;
import java.io.*;
import java.nio.file.*;
import org.json.*;

/** Line-delimited JSON on stdin for the browser UI test. Never included in the APK. */
public final class TestServer {
    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory("yj-ui-");
        Hub hub = new Hub(new Hub.Session(){
            public String secret(){return "";}
            public JSONObject identity(){return json("login","");}
            public void connect(JSONObject info,String token) {throw new UnsupportedOperationException();}
            public void signOut(){}
        }) {
            private int checks;
            @Override JSONObject update(long code) throws Exception {
                return updateInfo(json("versionName", "1.1.0", "versionCode", 10100,
                  "apk", "Yunjian-Workspace-1.1.0.apk", "sha256", sha(new byte[0]), "bytes", 5200000,
                  "repositoryDownload", ++checks > 1), code);
            }
            @Override JSONObject inspect(String name) { throw new Problem(503, "离线测试"); }
        };
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, UTF8))) {
            Workbench desk = new Workbench(temp.toFile(), hub, "1.0.0", 10000);
            try {
                Path pdf = Paths.get("build", "test-document.pdf");
                if (Files.isRegularFile(pdf)) desk.importFile(id("local:随手记"), "sample.pdf", Files.newInputStream(pdf));
                String line;
                while ((line = reader.readLine()) != null) {
                    try {
                        JSONObject q = new JSONObject(line);
                        JSONObject data = desk.request(q.getString("route"), q.getJSONObject("params"), q.getJSONObject("body"));
                        System.out.println(json("result", data));
                    } catch (Exception e) {
                        System.out.println(json("error", safeError(e), "status", e instanceof Problem ? ((Problem)e).status : 500));
                    }
                    System.out.flush();
                }
            } finally { desk.stop(); }
        } finally { cleanTemp(temp.toFile()); }
    }
}
