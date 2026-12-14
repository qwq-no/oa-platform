package com.example.oa.business.document.support;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Gotenberg 探活：它是「可选的本机依赖」（docx → PDF、坐标反查、盖章链路都要它），
 * 不属于代码正确性。没起容器时让用例 skip 并说明原因，而不是让整条回归变红
 * ——红在环境上，真正的失败就被淹了（B85）。
 * <p>
 * 只探活，不吞异常：连得上就照常断言，所以 skip 不会掩盖真实失败。
 */
public final class GotenbergProbe {

    private static final String DEFAULT_URL = "http://127.0.0.1:3000";

    /** 探活超时：容器没起时连接会立刻被拒，给 1.5s 足够覆盖 Docker 端口转发慢的情况。 */
    private static final int CONNECT_TIMEOUT_MS = 1500;

    private GotenbergProbe() {
    }

    /**
     * 用例要用的 Gotenberg 地址。环境变量 {@code GOTENBERG_URL} 优先（与运行期
     * {@code document.gotenberg.url} 同名），其次 JVM 参数 {@code -DGOTENBERG_URL=}，最后默认值。
     */
    public static String url() {
        String fromEnv = System.getenv("GOTENBERG_URL");
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv.trim();
        }
        String fromProp = System.getProperty("GOTENBERG_URL");
        if (fromProp != null && !fromProp.isBlank()) {
            return fromProp.trim();
        }
        return DEFAULT_URL;
    }

    /** 连不上就 {@code assumeTrue} 跳过；skip 信息带上地址，看日志就知道为什么跳过。 */
    public static void assumeAvailable() {
        String url = url();
        URI uri = URI.create(url);
        String host = uri.getHost() == null ? "127.0.0.1" : uri.getHost();
        int port = uri.getPort() > 0 ? uri.getPort()
                : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
        assumeTrue(reachable(host, port),
                () -> "Gotenberg 未运行（" + url + "）；已探测 " + host + ":" + port
                        + " 无响应，跳过该用例。需要时执行 `docker start oa-gotenberg` 后重跑即真实执行");
    }

    /** 只看端口是否可连：Gotenberg 版本间 /health 路径有差异，端口活就够判断「容器在不在」。 */
    private static boolean reachable(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
