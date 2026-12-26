package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;
import java.io.*;
import java.nio.file.*;
import org.json.*;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.RefSpec;

/** Line-delimited JSON on stdin for the browser UI test. Never included in the APK. */
public final class TestServer {
    private static final String PROJECT = "demo/journal";

    private static void change(Git git, Path remote, String text) throws Exception {
        Files.write(git.getRepository().getWorkTree().toPath().resolve("README.md"), text.getBytes(UTF8));
        git.add().addFilepattern("README.md").call();
        git.commit().setAuthor("Demo", "demo@example.org").setCommitter("Demo", "demo@example.org")
            .setMessage("更新示例文档").call();
        git.push().setRemote(remote.toUri().toString()).setRefSpecs(new RefSpec("refs/heads/main:refs/heads/main")).call();
    }

    /** A second checkout must see the tablet's push before it can contribute another change. */
    private static JSONObject otherDevice(Path temp, Path remote) throws Exception {
        try (Git git = Git.cloneRepository().setURI(remote.toUri().toString()).setBranch("main")
                .setDirectory(temp.resolve("second").toFile()).call()) {
            String text = string(Files.readAllBytes(temp.resolve("second/README.md")));
            require(text.contains("平板端修改"), 409, "测试远端未收到平板提交");
            change(git, remote, text + "\n另一台设备的更新\n");
            return json("received", true);
        }
    }

    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory("yj-ui-");
        Path remote = temp.resolve("demo.git");
        GitEnvironment.install(temp.resolve("config").toFile());
        try (Git bare = Git.init().setBare(true).setInitialBranch("main").setDirectory(remote.toFile()).call();
             Git seed = Git.init().setInitialBranch("main").setDirectory(temp.resolve("seed").toFile()).call()) {
            change(seed, remote, "# 示例仓库\n");
        }
        // Native sign-in is tested on the emulator. The WebView only sees
        // identity data here, with a deterministic cancellation and replacement.
        String[] login = {""};
        int accountVisits = 0;
        Hub hub = new Hub(new Hub.Session(){
            public String secret(){return "";}
            public JSONObject identity(){return json("login",login[0],"id",1);}
            public void connect(JSONObject info,String token) {throw new UnsupportedOperationException();}
            public void signOut(){login[0]="";}
        }) {
            private int checks;
            private boolean firstClone = true;
            @Override JSONArray catalog() {
                return new JSONArray().put(json("fullName", "demo/coast", "owner", "demo", "name", "coast",
                    "branch", "main", "visibility", "private", "size", 357, "local", false));
            }
            @Override JSONObject update(long code) throws Exception {
                checks++;
                if (checks == 4) return updateInfo(json("versionName", args[0], "versionCode", code,
                    "apk", "Yunjian-Workspace-" + args[0] + ".apk", "sha256", sha(new byte[0]), "bytes", 5200000), code);
                if (checks == 5) throw new IOException("simulated network outage");
                return updateInfo(json("versionName", "1.2.1", "versionCode", 10201,
                  "apk", "Yunjian-Workspace-1.2.1.apk", "sha256", sha(new byte[0]), "bytes", 5200000,
                  "repositoryDownload", checks > 1), code);
            }
            @Override public String origin(String name) {
                require(PROJECT.equals(name), 403, "测试仅使用本地模拟远端");
                return remote.toUri().toString();
            }
            @Override JSONObject inspect(String name, TransferControl transfer) {
                origin(name);
                if (transfer != null && firstClone) {
                    firstClone = false;
                    // Deterministic cancellation opportunity in the synthetic UI fixture.
                    try { Thread.sleep(60000); } catch (InterruptedException ignored) { transfer.check(); }
                }
                return json("fullName", PROJECT, "name", "journal", "owner", "demo", "visibility", "public",
                    "branch", "main", "size", 1, "local", false);
            }
        };
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, UTF8))) {
            Workbench desk = new Workbench(temp.toFile(), hub, args[0], Long.parseLong(args[1]));
            try {
                Path pdf = Paths.get("build", "test-document.pdf");
                if (Files.isRegularFile(pdf)) desk.importFile(id("local:随手记"), "sample.pdf", Files.newInputStream(pdf));
                String welcome = id("local:随手记");
                desk.importFile(welcome, "观察笔记.docx", new ByteArrayInputStream(DocxReaderTests.sample()));
                desk.importFile(welcome, "原始记录.DOC", new ByteArrayInputStream(LegacyWordTests.sample()));
                desk.importFile(welcome, "受损样本.docx", new ByteArrayInputStream(new byte[0]));
                String line;
                while ((line = reader.readLine()) != null) {
                    try {
                        JSONObject q = new JSONObject(line);
                        String route = q.getString("route");
                        JSONObject body = q.optJSONObject("body");
                        JSONObject data;
                        if (route.equals("account")) {
                            require(body.length() == 0 && q.getJSONObject("params").length()==0,
                                    400,"Credentials must not pass through the WebView");
                            accountVisits++;
                            if (accountVisits == 1) data = json("cancelled", true);
                            else {
                                login[0] = accountVisits == 2 ? "notebook" : "coastal-reader";
                                data = json("ok", true);
                            }
                        } else if (route.equals("disconnect")) {
                            desk.signOut();
                            data = json("ok", true);
                        } else if (route.equals("testWordImage")) {
                            JSONObject params = q.getJSONObject("params");
                            Path path = desk.files(params.getString("repo")).wordFile(params.getString("path"));
                            byte[] image = DocxReader.image(path,params.getString("entry"));
                            data = json("image",java.util.Base64.getEncoder().encodeToString(image));
                        } else if (route.equals("testChapters")) {
                            Path chart = desk.files(welcome).wordFile("观察笔记.docx");
                            byte[] image = DocxReader.image(chart, "word/media/line.png");
                            desk.importFile(welcome, "水温.png", new ByteArrayInputStream(image));
                            for (int n : new int[]{1, 2}) {
                                String chapter = "# 观测 " + n + "\n\n![各时段水温](水温.png)\n\n"
                                    + "上午记录\n\n从南岸出发。\n\n下午记录\n";
                                desk.importFile(welcome, "0" + n + ".md", new ByteArrayInputStream(chapter.getBytes(UTF8)));
                            }
                            data = json("repo", welcome);
                        } else if (route.equals("testImage")) {
                            JSONObject params = q.getJSONObject("params");
                            require(params.getString("repo").equals(welcome) && params.getString("path").equals("水温.png"),
                                    404, "测试图片不存在");
                            byte[] image = Files.readAllBytes(desk.files(welcome).resolve("水温.png"));
                            data = json("image",java.util.Base64.getEncoder().encodeToString(image));
                        } else if (route.equals("testOtherDevice")) data = otherDevice(temp, remote);
                        else if (route.equals("updateNow")) {
                            require(body.length() == 1, 400, "Only a previously checked version may be selected");
                            data = json("started", desk.takeUpdate(body.getLong("versionCode")).getBoolean("newer"));
                        } else data = desk.request(route, q.getJSONObject("params"), body);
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
