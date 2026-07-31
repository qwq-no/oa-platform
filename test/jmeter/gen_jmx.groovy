// Generate oa_permission_test.jmx — valid JMeter 5.6.3 XML
// Run: groovy gen_jmx.groovy

def H='${HOST}'; def P='${PORT}'

def assert200() { '          <ResponseAssertion guiclass="AssertionGui" testclass="ResponseAssertion" testname="断言200"><collectionProp name="Asserion.test_strings"><stringProp name="49586">200</stringProp></collectionProp><stringProp name="Assertion.test_field">Assertion.response_code</stringProp><intProp name="Assertion.test_type">8</intProp></ResponseAssertion><hashTree/>' }

def get(label, path) {
  def q = path.contains('?')
  def p = q ? path.split('\\?')[0] : path
  def args = q ? """<elementProp name="HTTPsampler.Arguments" elementType="Arguments" guiclass="HTTPArgumentsPanel" testclass="Arguments"><collectionProp name="Arguments.arguments"><elementProp name="yearMonth" elementType="HTTPArgument"><stringProp name="Argument.value">2026-07</stringProp></elementProp></collectionProp></elementProp>""" : ''
  """        <HTTPSamplerProxy guiclass="HttpTestSampleGui" testclass="HTTPSamplerProxy" testname="$label"><stringProp name="HTTPSampler.domain">$H</stringProp><stringProp name="HTTPSampler.port">$P</stringProp><stringProp name="HTTPSampler.protocol">http</stringProp><stringProp name="HTTPSampler.path">$p</stringProp><stringProp name="HTTPSampler.method">GET</stringProp><boolProp name="HTTPSampler.follow_redirects">true</boolProp><boolProp name="HTTPSampler.use_keepalive">true</boolProp>$args</HTTPSamplerProxy><hashTree>${assert200()}</hashTree>"""
}

def post(label, path, body) {
  """        <HTTPSamplerProxy guiclass="HttpTestSampleGui" testclass="HTTPSamplerProxy" testname="$label"><stringProp name="HTTPSampler.domain">$H</stringProp><stringProp name="HTTPSampler.port">$P</stringProp><stringProp name="HTTPSampler.protocol">http</stringProp><stringProp name="HTTPSampler.path">$path</stringProp><stringProp name="HTTPSampler.method">POST</stringProp><boolProp name="HTTPSampler.follow_redirects">true</boolProp><boolProp name="HTTPSampler.use_keepalive">true</boolProp><boolProp name="HTTPSampler.postBodyRaw">true</boolProp><elementProp name="HTTPsampler.Arguments" elementType="Arguments"><collectionProp name="Arguments.arguments"><elementProp name="" elementType="HTTPArgument"><boolProp name="HTTPArgument.always_encode">false</boolProp><stringProp name="Argument.value">$body</stringProp><stringProp name="Argument.metadata">=</stringProp></elementProp></collectionProp></elementProp></HTTPSamplerProxy><hashTree>${assert200()}</hashTree>"""
}

def loginSampler(label, user, pw) {
  post(label, '/api/auth/login', """{&quot;username&quot;:&quot;$user&quot;,&quot;password&quot;:&quot;$pw&quot;}""")
}

def deptSampler(label, name, pidProp, sort) {
  def pid = pidProp ? """,&quot;parentId&quot;:&quot;\\\${__P($pidProp)}&quot;""" : ''
  post(label, '/api/departments', """{&quot;name&quot;:&quot;$name&quot;$pid,&quot;sortOrder&quot;:$sort}""")
}

def empSampler(label, eno, name, deptProp, roles) {
  post(label, '/api/employees', """{&quot;employeeNo&quot;:&quot;$eno&quot;,&quot;realName&quot;:&quot;$name&quot;,&quot;departmentId&quot;:&quot;\\\${__P($deptProp)}&quot;,&quot;roleIds&quot;:[$roles]}""")
}

def jsonExtractor(var) {
  """          <JSONPostProcessor guiclass="JSONPostProcessorGui" testclass="JSONPostProcessor" testname="提取$var"><stringProp name="JSONPostProcessor.referenceNames">$var</stringProp><stringProp name="JSONPostProcessor.jsonPathExprs">\$.data.accessToken</stringProp><stringProp name="JSONPostProcessor.match_numbers">1</stringProp></JSONPostProcessor><hashTree/>"""
}

def jsr223(label, code) {
  """        <JSR223PostProcessor guiclass="TestBeanGUI" testclass="JSR223PostProcessor" testname="$label"><stringProp name="cacheKey">true</stringProp><stringProp name="script">$code</stringProp><stringProp name="scriptLanguage">groovy</stringProp></JSR223PostProcessor><hashTree/>"""
}

def jsr223Pre(label, code) {
  """        <JSR223PreProcessor guiclass="TestBeanGUI" testclass="JSR223PreProcessor" testname="$label"><stringProp name="cacheKey">true</stringProp><stringProp name="script">$code</stringProp><stringProp name="scriptLanguage">groovy</stringProp></JSR223PreProcessor><hashTree/>"""
}

def tokenLogin(label, user, pw, var) {
  loginSampler(label, user, pw) + jsonExtractor(var)
}

def ctHeader() {
  '        <HeaderManager guiclass="HeaderPanel" testclass="HeaderManager" testname="CT"><collectionProp name="HeaderManager.headers"><elementProp name="" elementType="Header"><stringProp name="Header.name">Content-Type</stringProp><stringProp name="Header.value">application/json</stringProp></elementProp></collectionProp></HeaderManager><hashTree/>'
}

def authHeader() {
  '        <HeaderManager guiclass="HeaderPanel" testclass="HeaderManager" testname="Auth+CT"><collectionProp name="HeaderManager.headers"><elementProp name="" elementType="Header"><stringProp name="Header.name">Content-Type</stringProp><stringProp name="Header.value">application/json</stringProp></elementProp><elementProp name="" elementType="Header"><stringProp name="Header.name">Authorization</stringProp><stringProp name="Header.value">Bearer \\${token}</stringProp></elementProp></collectionProp></HeaderManager><hashTree/>'
}

def threadGroup(name, loops, isSetup) {
  def cls = isSetup ? 'SetupThreadGroup' : 'ThreadGroup'
  def gui = isSetup ? 'SetupThreadGroupGui' : 'ThreadGroupGui'
  """      <$cls guiclass="$gui" testclass="$cls" testname="$name">
        <stringProp name="ThreadGroup.on_sample_error">continue</stringProp>
        <intProp name="ThreadGroup.num_threads">1</intProp><intProp name="ThreadGroup.ramp_time">1</intProp>
        <elementProp name="ThreadGroup.main_controller" elementType="LoopController" guiclass="LoopControlPanel" testclass="LoopController">
          <boolProp name="LoopController.continue_forever">false</boolProp><stringProp name="LoopController.loops">$loops</stringProp>
        </elementProp>
      </$cls>
      <hashTree>"""
}

def listener(name, cls) {
  """      <ResultCollector guiclass="$cls" testclass="ResultCollector" testname="$name"><boolProp name="ResultCollector.error_logging">false</boolProp><objProp><name>saveConfig</name><value class="SampleSaveConfiguration"><time>true</time><latency>true</latency><timestamp>true</timestamp><success>true</success><label>true</label><code>true</code><message>true</message><threadName>true</threadName><dataType>true</dataType><encoding>false</encoding><assertions>true</assertions><subresults>true</subresults><responseData>false</responseData><samplerData>false</samplerData><xml>false</xml><fieldNames>true</fieldNames></value></objProp></ResultCollector><hashTree/>"""
}

// ====================== BUILD ======================

def sb = new StringBuilder()
sb.append('''<?xml version="1.0" encoding="UTF-8"?>
<jmeterTestPlan version="1.2" properties="5.0" jmeter="5.6.3">
  <hashTree>
    <TestPlan guiclass="TestPlanGui" testclass="TestPlan" testname="OA — 全功能权限测试（5角色×全部接口）">
      <stringProp name="TestPlan.comments">setUp创建数据→5角色遍历25个接口。8080 Gateway入口，两层权限校验。serialize_threadgroups=true确保setUp先跑完。</stringProp>
      <boolProp name="TestPlan.serialize_threadgroups">true</boolProp>
      <boolProp name="TestPlan.tearDown_on_shutdown">true</boolProp>
      <elementProp name="TestPlan.user_defined_variables" elementType="Arguments">
        <collectionProp name="Arguments.arguments">
          <elementProp name="HOST" elementType="Argument"><stringProp name="Argument.name">HOST</stringProp><stringProp name="Argument.value">localhost</stringProp></elementProp>
          <elementProp name="PORT" elementType="Argument"><stringProp name="Argument.name">PORT</stringProp><stringProp name="Argument.value">8080</stringProp></elementProp>
        </collectionProp>
      </elementProp>
    </TestPlan>
    <hashTree>
''')

// ---------- setUp ----------
sb.append(threadGroup('setUp-初始化数据', '1', true))
sb.append(ctHeader())
sb.append(tokenLogin('S1-Admin登录', 'admin', 'admin123', 'adminToken'))
sb.append(deptSampler('S2-创建公司', '公司', '', 1))
sb.append(deptSampler('S3-创建技术部', '技术部', 'rootDeptId', 1))
sb.append(deptSampler('S4-创建人事部', '人事部', 'rootDeptId', 2))
sb.append(empSampler('S5-创建Boss(admin)', 'BOSS001', '张老板', 'rootDeptId', '"r1"'))
sb.append(empSampler('S6-创建HR(hr)', 'HR001', '李人事', 'hrDeptId', '"r2"'))
sb.append(tokenLogin('S7-Boss登录', 'BOSS001', '123456', 'bossToken'))
sb.append(tokenLogin('S8-HR登录', 'HR001', '123456', 'hrToken'))
sb.append(empSampler('S9-HR创建主管(manager)', 'MGR001', '王主管', 'techDeptId', '"r3"'))
sb.append(empSampler('S10-HR创建员工(employee)', 'EMP001', '赵员工', 'techDeptId', '"r4"'))
sb.append(jsr223('存凭据', '''props.put("r.0.u","admin");props.put("r.0.p","admin123");props.put("r.0.n","Admin")
props.put("r.1.u","BOSS001");props.put("r.1.p","123456");props.put("r.1.n","Boss")
props.put("r.2.u","HR001");props.put("r.2.p","123456");props.put("r.2.n","HR")
props.put("r.3.u","MGR001");props.put("r.3.p","123456");props.put("r.3.n","Manager")
props.put("r.4.u","EMP001");props.put("r.4.p","123456");props.put("r.4.n","Employee")
props.put("r.c","5")'''))
sb.append('      </hashTree>\n')

// ---------- main test ----------
sb.append(threadGroup('权限遍历(5角色)', '5', false))
sb.append(authHeader())
sb.append(jsr223Pre('切换角色', 'def i=vars.getIteration()-1;vars.put("ROLE_USER",props.get("r."+i+".u"));vars.put("ROLE_PASS",props.get("r."+i+".p"));vars.put("ROLE_NAME",props.get("r."+i+".n"));vars.put("ROLE_IDX",""+i)'))

// Login for current role
sb.append('''        <HTTPSamplerProxy guiclass="HttpTestSampleGui" testclass="HTTPSamplerProxy" testname="登录-\\${ROLE_NAME}"><stringProp name="HTTPSampler.domain">\\${HOST}</stringProp><stringProp name="HTTPSampler.port">\\${PORT}</stringProp><stringProp name="HTTPSampler.protocol">http</stringProp><stringProp name="HTTPSampler.path">/api/auth/login</stringProp><stringProp name="HTTPSampler.method">POST</stringProp><boolProp name="HTTPSampler.follow_redirects">true</boolProp><boolProp name="HTTPSampler.use_keepalive">true</boolProp><boolProp name="HTTPSampler.postBodyRaw">true</boolProp><elementProp name="HTTPsampler.Arguments" elementType="Arguments"><collectionProp name="Arguments.arguments"><elementProp name="" elementType="HTTPArgument"><boolProp name="HTTPArgument.always_encode">false</boolProp><stringProp name="Argument.value">{&quot;username&quot;:&quot;\\${ROLE_USER}&quot;,&quot;password&quot;:&quot;\\${ROLE_PASS}&quot;}</stringProp></elementProp></collectionProp></elementProp></HTTPSamplerProxy>
        <hashTree>
          <HeaderManager guiclass="HeaderPanel" testclass="HeaderManager" testname="CT-only"><collectionProp name="HeaderManager.headers"><elementProp name="" elementType="Header"><stringProp name="Header.name">Content-Type</stringProp><stringProp name="Header.value">application/json</stringProp></elementProp></collectionProp></HeaderManager><hashTree/>
          <JSONPostProcessor guiclass="JSONPostProcessorGui" testclass="JSONPostProcessor" testname="提取token"><stringProp name="JSONPostProcessor.referenceNames">token</stringProp><stringProp name="JSONPostProcessor.jsonPathExprs">$.data.accessToken</stringProp><stringProp name="JSONPostProcessor.match_numbers">1</stringProp><stringProp name="JSONPostProcessor.defaultValues">NOT_FOUND</stringProp></JSONPostProcessor><hashTree/>
        </hashTree>
''')

// All endpoints
sb.append(get('GET /api/auth/menus', '/api/auth/menus'))
sb.append(get('GET /api/employees', '/api/employees'))
sb.append(post('POST /api/employees', '/api/employees', '''{&quot;employeeNo&quot;:&quot;TT${__time(yyMMddHHmmss,)}&quot;,&quot;realName&quot;:&quot;tmp&quot;,&quot;departmentId&quot;:&quot;${__P(rootDeptId)}&quot;,&quot;roleIds&quot;:[&quot;r4&quot;]}'''))
sb.append(post('PUT /api/employees/__d', '/api/employees/__dummy', '{&quot;phone&quot;:&quot;13800000000&quot;}'))
sb.append('''        <HTTPSamplerProxy guiclass="HttpTestSampleGui" testclass="HTTPSamplerProxy" testname="DELETE /api/employees/__d"><stringProp name="HTTPSampler.domain">$H</stringProp><stringProp name="HTTPSampler.port">$P</stringProp><stringProp name="HTTPSampler.protocol">http</stringProp><stringProp name="HTTPSampler.path">/api/employees/__dummy</stringProp><stringProp name="HTTPSampler.method">DELETE</stringProp><boolProp name="HTTPSampler.follow_redirects">true</boolProp><boolProp name="HTTPSampler.use_keepalive">true</boolProp></HTTPSamplerProxy><hashTree>${assert200()}</hashTree>''')
sb.append(get('GET /api/departments', '/api/departments'))
sb.append(post('POST /api/departments', '/api/departments', '''{&quot;name&quot;:&quot;Tmp${__time(yyMMddHHmmss,)}&quot;,&quot;parentId&quot;:&quot;${__P(rootDeptId)}&quot;}'''))
sb.append(get('GET /api/roles', '/api/roles'))
sb.append(post('POST /api/roles', '/api/roles', '''{&quot;code&quot;:&quot;t${__time(yyMMddHHmmss,)}&quot;,&quot;name&quot;:&quot;tmp&quot;}'''))
sb.append(get('GET /api/menus', '/api/menus'))
sb.append(post('POST /api/attendance/check-in', '/api/attendance/check-in', '{}'))
sb.append(get('GET /api/attendance/today', '/api/attendance/today'))
sb.append(get('GET /api/attendance/records?yearMonth=2026-07', '/api/attendance/records?yearMonth=2026-07'))
sb.append(post('POST /api/leaves', '/api/leaves', '''{&quot;leaveType&quot;:&quot;事假&quot;,&quot;startDate&quot;:&quot;2026-07-20&quot;,&quot;endDate&quot;:&quot;2026-07-21&quot;,&quot;reason&quot;:&quot;test&quot;}'''))
sb.append(get('GET /api/leaves/my', '/api/leaves/my'))
sb.append(get('GET /api/leaves/pending', '/api/leaves/pending'))
sb.append(get('GET /api/notifications', '/api/notifications'))
sb.append(post('POST /api/notifications', '/api/notifications', '''{&quot;title&quot;:&quot;T${__time(yyMMddHHmmss,)}&quot;,&quot;content&quot;:&quot;test&quot;,&quot;type&quot;:&quot;notice&quot;}'''))
sb.append(get('GET /api/dashboard', '/api/dashboard'))
sb.append(get('GET /api/profile', '/api/profile'))
sb.append(post('POST /api/auth/logout', '/api/auth/logout', '{}'))

sb.append('      </hashTree>\n')

// Listeners
sb.append(listener('察看结果树', 'ViewResultsFullVisualizer'))
sb.append(listener('聚合报告', 'SummaryReport'))

sb.append('    </hashTree>\n  </hashTree>\n</jmeterTestPlan>')

def out = new File('oa_permission_test.jmx')
out.text = sb.toString()
println "Generated: ${out.absolutePath} (${out.length()} bytes)"
