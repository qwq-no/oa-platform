import java.io.*;
import java.nio.file.*;

/** 编译: javac GenJmx.java && java GenJmx */
public class GenJmx {
    static final String H = "${HOST}", P = "${PORT}";

    public static void main(String[] a) throws Exception {
        StringBuilder s = new StringBuilder();
        s.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        s.append("<jmeterTestPlan version=\"1.2\" properties=\"5.0\" jmeter=\"5.6.3\">\n  <hashTree>\n");
        s.append(plan());
        setUp(s);
        mainTest(s);
        listeners(s);
        s.append("    </hashTree>\n  </hashTree>\n</jmeterTestPlan>");
        Path out = Path.of("oa_permission_test.jmx");
        Files.writeString(out, s.toString());
        System.out.println("OK: " + out.toAbsolutePath() + " (" + Files.size(out) + " bytes)");
    }

    static String plan() {
        return "    <TestPlan guiclass=\"TestPlanGui\" testclass=\"TestPlan\" testname=\"OA - 全功能权限测试\">\n" +
        "      <stringProp name=\"TestPlan.comments\">setUp创建部门+各角色用户，5角色遍历25个接口。8080 Gateway两层权限校验</stringProp>\n" +
        "      <boolProp name=\"TestPlan.serialize_threadgroups\">true</boolProp>\n" +
        "      <boolProp name=\"TestPlan.tearDown_on_shutdown\">true</boolProp>\n" +
        "      <elementProp name=\"TestPlan.user_defined_variables\" elementType=\"Arguments\">\n" +
        "        <collectionProp name=\"Arguments.arguments\">\n" +
        "          <elementProp name=\"HOST\" elementType=\"Argument\"><stringProp name=\"Argument.name\">HOST</stringProp><stringProp name=\"Argument.value\">localhost</stringProp></elementProp>\n" +
        "          <elementProp name=\"PORT\" elementType=\"Argument\"><stringProp name=\"Argument.name\">PORT</stringProp><stringProp name=\"Argument.value\">8080</stringProp></elementProp>\n" +
        "        </collectionProp>\n" +
        "      </elementProp>\n" +
        "    </TestPlan>\n    <hashTree>\n";
    }

    static void setUp(StringBuilder s) {
        s.append("      <SetupThreadGroup guiclass=\"SetupThreadGroupGui\" testclass=\"SetupThreadGroup\" testname=\"setUp\">\n");
        s.append("        <stringProp name=\"ThreadGroup.on_sample_error\">continue</stringProp>\n");
        s.append("        <intProp name=\"ThreadGroup.num_threads\">1</intProp>\n");
        s.append("        <intProp name=\"ThreadGroup.ramp_time\">1</intProp>\n");
        s.append("        <elementProp name=\"ThreadGroup.main_controller\" elementType=\"LoopController\" guiclass=\"LoopControlPanel\" testclass=\"LoopController\">\n");
        s.append("          <boolProp name=\"LoopController.continue_forever\">false</boolProp>\n");
        s.append("          <stringProp name=\"LoopController.loops\">1</stringProp>\n");
        s.append("        </elementProp>\n");
        s.append("      </SetupThreadGroup>\n      <hashTree>\n");
        s.append(ctHdr());
        s.append(loginT("S1-Admin","admin","admin123","adminToken"));
        s.append(setupDept("S2-创建公司","公司","",1));
        s.append(setupDept("S3-创建技术部","技术部","rootDeptId",1));
        s.append(setupDept("S4-创建人事部","人事部","rootDeptId",2));
        s.append(setupEmp("S5-创建Boss","BOSS001","张老板","rootDeptId","\"r1\""));
        s.append(setupEmp("S6-创建HR","HR001","李人事","hrDeptId","\"r2\""));
        s.append(loginT("S7-Boss登录","BOSS001","123456","bossToken"));
        s.append(loginT("S8-HR登录","HR001","123456","hrToken"));
        s.append(setupEmp("S9-创建主管","MGR001","王主管","techDeptId","\"r3\""));
        s.append(setupEmp("S10-创建员工","EMP001","赵员工","techDeptId","\"r4\""));
        String cred = "props.put(\"r.0.u\",\"admin\");props.put(\"r.0.p\",\"admin123\");props.put(\"r.0.n\",\"Admin\");\n"+
        "props.put(\"r.1.u\",\"BOSS001\");props.put(\"r.1.p\",\"123456\");props.put(\"r.1.n\",\"Boss\");\n"+
        "props.put(\"r.2.u\",\"HR001\");props.put(\"r.2.p\",\"123456\");props.put(\"r.2.n\",\"HR\");\n"+
        "props.put(\"r.3.u\",\"MGR001\");props.put(\"r.3.p\",\"123456\");props.put(\"r.3.n\",\"Manager\");\n"+
        "props.put(\"r.4.u\",\"EMP001\");props.put(\"r.4.p\",\"123456\");props.put(\"r.4.n\",\"Employee\");\n"+
        "props.put(\"r.c\",\"5\")";
        s.append(jsr223Post("存凭据",cred));
        s.append("      </hashTree>\n");
    }

    static void mainTest(StringBuilder s) {
        s.append("      <ThreadGroup guiclass=\"ThreadGroupGui\" testclass=\"ThreadGroup\" testname=\"权限遍历(5角色)\">\n");
        s.append("        <stringProp name=\"ThreadGroup.on_sample_error\">continue</stringProp>\n");
        s.append("        <intProp name=\"ThreadGroup.num_threads\">1</intProp>\n");
        s.append("        <intProp name=\"ThreadGroup.ramp_time\">1</intProp>\n");
        s.append("        <elementProp name=\"ThreadGroup.main_controller\" elementType=\"LoopController\" guiclass=\"LoopControlPanel\" testclass=\"LoopController\">\n");
        s.append("          <boolProp name=\"LoopController.continue_forever\">false</boolProp>\n");
        s.append("          <stringProp name=\"LoopController.loops\">5</stringProp>\n");
        s.append("        </elementProp>\n");
        s.append("      </ThreadGroup>\n      <hashTree>\n");
        s.append(authHdr());
        s.append(jsr223Pre("切换角色","def i=vars.getIteration()-1;vars.put(\"ROLE_USER\",props.get(\"r.\"+i+\".u\"));vars.put(\"ROLE_PASS\",props.get(\"r.\"+i+\".p\"));vars.put(\"ROLE_NAME\",props.get(\"r.\"+i+\".n\"));vars.put(\"ROLE_IDX\",\"\"+i)"));
        // login for current role (CT-only header, no Auth)
        s.append(sampler("登录-${ROLE_NAME}","/api/auth/login","POST","{\"username\":\"${ROLE_USER}\",\"password\":\"${ROLE_PASS}\"}",true));
        s.append("        <hashTree>\n");
        s.append("          <HeaderManager guiclass=\"HeaderPanel\" testclass=\"HeaderManager\" testname=\"CT-only\"><collectionProp name=\"HeaderManager.headers\"><elementProp name=\"\" elementType=\"Header\"><stringProp name=\"Header.name\">Content-Type</stringProp><stringProp name=\"Header.value\">application/json</stringProp></elementProp></collectionProp></HeaderManager><hashTree/>\n");
        s.append("          <JSONPostProcessor guiclass=\"JSONPostProcessorGui\" testclass=\"JSONPostProcessor\" testname=\"提取token\"><stringProp name=\"JSONPostProcessor.referenceNames\">token</stringProp><stringProp name=\"JSONPostProcessor.jsonPathExprs\">$.data.accessToken</stringProp><stringProp name=\"JSONPostProcessor.match_numbers\">1</stringProp><stringProp name=\"JSONPostProcessor.defaultValues\">NOT_FOUND</stringProp></JSONPostProcessor><hashTree/>\n");
        s.append("        </hashTree>\n");
        // 25 endpoints
        s.append(get("GET /api/auth/menus","/api/auth/menus"));
        s.append(get("GET /api/employees","/api/employees"));
        s.append(post("POST /api/employees","/api/employees","{\"employeeNo\":\"TT${__time(yyMMddHHmmss,)}\",\"realName\":\"tmp\",\"departmentId\":\"${__P(rootDeptId)}\",\"roleIds\":[\"r4\"]}"));
        s.append(put("PUT /api/employees/_d","/api/employees/__dummy","{\"phone\":\"13800000000\"}"));
        s.append(del("DELETE /api/employees/_d","/api/employees/__dummy"));
        s.append(get("GET /api/departments","/api/departments"));
        s.append(post("POST /api/departments","/api/departments","{\"name\":\"Tmp${__time(yyMMddHHmmss,)}\",\"parentId\":\"${__P(rootDeptId)}\"}"));
        s.append(get("GET /api/roles","/api/roles"));
        s.append(post("POST /api/roles","/api/roles","{\"code\":\"t${__time(yyMMddHHmmss,)}\",\"name\":\"tmp\"}"));
        s.append(get("GET /api/menus","/api/menus"));
        s.append(post("POST /api/attendance/check-in","/api/attendance/check-in","{}"));
        s.append(get("GET /api/attendance/today","/api/attendance/today"));
        s.append(get("GET /api/attendance/records","/api/attendance/records?yearMonth=2026-07"));
        s.append(post("POST /api/leaves","/api/leaves","{\"leaveType\":\"事假\",\"startDate\":\"2026-07-20\",\"endDate\":\"2026-07-21\",\"reason\":\"test\"}"));
        s.append(get("GET /api/leaves/my","/api/leaves/my"));
        s.append(get("GET /api/leaves/pending","/api/leaves/pending"));
        s.append(get("GET /api/notifications","/api/notifications"));
        s.append(post("POST /api/notifications","/api/notifications","{\"title\":\"T${__time(yyMMddHHmmss,)}\",\"content\":\"test\",\"type\":\"notice\"}"));
        s.append(get("GET /api/dashboard","/api/dashboard"));
        s.append(get("GET /api/profile","/api/profile"));
        s.append(post("POST /api/auth/logout","/api/auth/logout","{}"));
        s.append("      </hashTree>\n");
    }

    static void listeners(StringBuilder s) {
        s.append("      <ResultCollector guiclass=\"ViewResultsFullVisualizer\" testclass=\"ResultCollector\" testname=\"察看结果树\"><boolProp name=\"ResultCollector.error_logging\">false</boolProp><objProp><name>saveConfig</name><value class=\"SampleSaveConfiguration\"><time>true</time><latency>true</latency><timestamp>true</timestamp><success>true</success><label>true</label><code>true</code><message>true</message><threadName>true</threadName><dataType>true</dataType><encoding>false</encoding><assertions>true</assertions><subresults>true</subresults><responseData>false</responseData><samplerData>false</samplerData><xml>false</xml><fieldNames>true</fieldNames></value></objProp></ResultCollector><hashTree/>\n");
        s.append("      <ResultCollector guiclass=\"SummaryReport\" testclass=\"ResultCollector\" testname=\"聚合报告\"><boolProp name=\"ResultCollector.error_logging\">false</boolProp><objProp><name>saveConfig</name><value class=\"SampleSaveConfiguration\"><time>true</time><latency>true</latency><timestamp>true</timestamp><success>true</success><label>true</label><code>true</code><message>true</message><threadName>true</threadName><dataType>true</dataType><encoding>false</encoding><assertions>true</assertions><subresults>true</subresults><responseData>false</responseData><samplerData>false</samplerData><xml>false</xml><fieldNames>true</fieldNames></value></objProp></ResultCollector><hashTree/>\n");
    }

    // ---- primitives ----
    static String get(String label, String path) { return sampler(label,path,"GET",null,false); }
    static String post(String label, String path, String body) { return sampler(label,path,"POST",body,false); }
    static String put(String label, String path, String body) { return sampler(label,path,"PUT",body,false); }
    static String del(String label, String path) { return sampler(label,path,"DELETE",null,false); }

    static String sampler(String label, String path, String method, String body, boolean loginFlag) {
        StringBuilder s = new StringBuilder();
        s.append("        <HTTPSamplerProxy guiclass=\"HttpTestSampleGui\" testclass=\"HTTPSamplerProxy\" testname=\"").append(esc(label)).append("\">\n");
        s.append("          <stringProp name=\"HTTPSampler.domain\">").append(H).append("</stringProp>\n");
        s.append("          <stringProp name=\"HTTPSampler.port\">").append(P).append("</stringProp>\n");
        s.append("          <stringProp name=\"HTTPSampler.protocol\">http</stringProp>\n");
        s.append("          <stringProp name=\"HTTPSampler.path\">").append(path).append("</stringProp>\n");
        s.append("          <stringProp name=\"HTTPSampler.method\">").append(method).append("</stringProp>\n");
        s.append("          <boolProp name=\"HTTPSampler.follow_redirects\">true</boolProp>\n");
        s.append("          <boolProp name=\"HTTPSampler.use_keepalive\">true</boolProp>\n");
        if (body != null) {
            s.append("          <boolProp name=\"HTTPSampler.postBodyRaw\">true</boolProp>\n");
            s.append("          <elementProp name=\"HTTPsampler.Arguments\" elementType=\"Arguments\">\n");
            s.append("            <collectionProp name=\"Arguments.arguments\">\n");
            s.append("              <elementProp name=\"\" elementType=\"HTTPArgument\">\n");
            s.append("                <boolProp name=\"HTTPArgument.always_encode\">false</boolProp>\n");
            s.append("                <stringProp name=\"Argument.value\">").append(esc(body)).append("</stringProp>\n");
            s.append("                <stringProp name=\"Argument.metadata\">=</stringProp>\n");
            s.append("              </elementProp>\n");
            s.append("            </collectionProp>\n");
            s.append("          </elementProp>\n");
        }
        s.append("        </HTTPSamplerProxy>\n");
        if (!loginFlag) {
            s.append("        <hashTree>\n");
            s.append(assert200());
            s.append("        </hashTree>\n");
        }
        return s.toString();
    }

    static String assert200() {
        return "          <ResponseAssertion guiclass=\"AssertionGui\" testclass=\"ResponseAssertion\" testname=\"断言200\">\n" +
               "            <collectionProp name=\"Asserion.test_strings\"><stringProp name=\"49586\">200</stringProp></collectionProp>\n" +
               "            <stringProp name=\"Assertion.test_field\">Assertion.response_code</stringProp>\n" +
               "            <intProp name=\"Assertion.test_type\">8</intProp>\n" +
               "          </ResponseAssertion>\n          <hashTree/>\n";
    }

    static String ctHdr() {
        return "        <HeaderManager guiclass=\"HeaderPanel\" testclass=\"HeaderManager\" testname=\"CT\"><collectionProp name=\"HeaderManager.headers\"><elementProp name=\"\" elementType=\"Header\"><stringProp name=\"Header.name\">Content-Type</stringProp><stringProp name=\"Header.value\">application/json</stringProp></elementProp></collectionProp></HeaderManager><hashTree/>\n";
    }

    static String authHdr() {
        return "        <HeaderManager guiclass=\"HeaderPanel\" testclass=\"HeaderManager\" testname=\"Auth+CT\"><collectionProp name=\"HeaderManager.headers\"><elementProp name=\"\" elementType=\"Header\"><stringProp name=\"Header.name\">Content-Type</stringProp><stringProp name=\"Header.value\">application/json</stringProp></elementProp><elementProp name=\"\" elementType=\"Header\"><stringProp name=\"Header.name\">Authorization</stringProp><stringProp name=\"Header.value\">Bearer ${token}</stringProp></elementProp></collectionProp></HeaderManager><hashTree/>\n";
    }

    static String loginT(String label, String user, String pw, String var) {
        StringBuilder s = new StringBuilder();
        s.append(sampler(label,"/api/auth/login","POST","{\"username\":\""+user+"\",\"password\":\""+pw+"\"}",true));
        s.append("        <hashTree>\n");
        s.append(ctHdr());
        s.append("          <JSONPostProcessor guiclass=\"JSONPostProcessorGui\" testclass=\"JSONPostProcessor\" testname=\"提取").append(var).append("\">\n");
        s.append("            <stringProp name=\"JSONPostProcessor.referenceNames\">").append(var).append("</stringProp>\n");
        s.append("            <stringProp name=\"JSONPostProcessor.jsonPathExprs\">$.data.accessToken</stringProp>\n");
        s.append("            <stringProp name=\"JSONPostProcessor.match_numbers\">1</stringProp>\n");
        s.append("            <stringProp name=\"JSONPostProcessor.defaultValues\">NOT_FOUND</stringProp>\n");
        s.append("          </JSONPostProcessor><hashTree/>\n");
        s.append(assert200());
        s.append("        </hashTree>\n");
        return s.toString();
    }

    static String setupDept(String label, String name, String pidProp, int sort) {
        String pid = pidProp.isEmpty() ? "" : ",\"parentId\":\"${__P(" + pidProp + ")}\"";
        String body = "{\"name\":\"" + name + "\"" + pid + ",\"sortOrder\":" + sort + "}";
        StringBuilder s = new StringBuilder();
        s.append(sampler(label,"/api/departments","POST",body,true));
        s.append("        <hashTree>\n");
        s.append(ctHdr());
        s.append("          <HeaderManager guiclass=\"HeaderPanel\" testclass=\"HeaderManager\" testname=\"Auth\"><collectionProp name=\"HeaderManager.headers\"><elementProp name=\"\" elementType=\"Header\"><stringProp name=\"Header.name\">Authorization</stringProp><stringProp name=\"Header.value\">Bearer ${adminToken}</stringProp></elementProp></collectionProp></HeaderManager><hashTree/>\n");
        s.append(assert200());
        s.append("        </hashTree>\n");
        return s.toString();
    }

    static String setupEmp(String label, String eno, String rname, String deptProp, String roles) {
        String body = "{\"employeeNo\":\""+eno+"\",\"realName\":\""+rname+"\",\"departmentId\":\"${__P("+deptProp+")}\",\"roleIds\":["+roles+"]}";
        StringBuilder s = new StringBuilder();
        s.append(sampler(label,"/api/employees","POST",body,true));
        s.append("        <hashTree>\n");
        s.append(ctHdr());
        s.append("          <HeaderManager guiclass=\"HeaderPanel\" testclass=\"HeaderManager\" testname=\"Auth\"><collectionProp name=\"HeaderManager.headers\"><elementProp name=\"\" elementType=\"Header\"><stringProp name=\"Header.name\">Authorization</stringProp><stringProp name=\"Header.value\">Bearer ${adminToken}</stringProp></elementProp></collectionProp></HeaderManager><hashTree/>\n");
        s.append(assert200());
        s.append("        </hashTree>\n");
        return s.toString();
    }

    static String jsr223Post(String label, String code) {
        return "        <JSR223PostProcessor guiclass=\"TestBeanGUI\" testclass=\"JSR223PostProcessor\" testname=\""+label+"\"><stringProp name=\"cacheKey\">true</stringProp><stringProp name=\"script\">"+esc(code)+"</stringProp><stringProp name=\"scriptLanguage\">groovy</stringProp></JSR223PostProcessor><hashTree/>\n";
    }

    static String jsr223Pre(String label, String code) {
        return "        <JSR223PreProcessor guiclass=\"TestBeanGUI\" testclass=\"JSR223PreProcessor\" testname=\""+label+"\"><stringProp name=\"cacheKey\">true</stringProp><stringProp name=\"script\">"+esc(code)+"</stringProp><stringProp name=\"scriptLanguage\">groovy</stringProp></JSR223PreProcessor><hashTree/>\n";
    }

    static String esc(String s) {
        return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;");
    }
}
