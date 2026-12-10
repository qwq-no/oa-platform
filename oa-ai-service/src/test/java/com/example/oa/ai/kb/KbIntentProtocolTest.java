package com.example.oa.ai.kb;

import com.example.oa.common.dto.KbIntentResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 意图判定输出解析（B59）：围栏/闲聊、非法 intent、越界天数都要能救回来或安全降级。
 */
class KbIntentProtocolTest {

    @Test
    @DisplayName("带 ```json 围栏与寒暄：照样抠出 JSON")
    void parsesFencedJson() {
        KbIntentResponse response = new KbIntentResponse();

        KbIntentProtocol.fill("""
                好的，判定如下：
                ```json
                {"intent":"instance","employeeNo":"emp9006","deptName":"人事组","days":5,"leaveType":"ANNUAL"}
                ```
                以上就是结果。""", response);

        assertThat(response.isDegraded()).isFalse();
        assertThat(response.getIntent()).isEqualTo("instance");
        assertThat(response.getEmployeeNo()).isEqualTo("EMP9006");
        assertThat(response.getDeptName()).isEqualTo("人事组");
        assertThat(response.getDays()).isEqualTo(5);
        assertThat(response.getLeaveType()).isEqualTo("ANNUAL");
    }

    @Test
    @DisplayName("intent 不在三值内：降级 policy")
    void invalidIntent_degrades() {
        KbIntentResponse response = new KbIntentResponse();

        KbIntentProtocol.fill("{\"intent\":\"chitchat\"}", response);

        assertThat(response.getIntent()).isEqualTo("policy");
        assertThat(response.isDegraded()).isTrue();
        assertThat(response.getReason()).contains("intent 非法");
    }

    @Test
    @DisplayName("没有 JSON：降级 policy，不抛异常")
    void noJson_degrades() {
        KbIntentResponse response = new KbIntentResponse();

        KbIntentProtocol.fill("这是一段普通回答", response);

        assertThat(response.getIntent()).isEqualTo("policy");
        assertThat(response.isDegraded()).isTrue();
    }

    @Test
    @DisplayName("天数越界/非数字：置空，不因脏数据给出奇怪的审批链")
    void weirdDays_ignored() {
        KbIntentResponse response = new KbIntentResponse();

        KbIntentProtocol.fill("{\"intent\":\"policy\",\"days\":9999}", response);

        assertThat(response.isDegraded()).isFalse();
        assertThat(response.getDays()).isNull();

        KbIntentResponse second = new KbIntentResponse();
        KbIntentProtocol.fill("{\"intent\":\"mixed\",\"days\":\"五\"}", second);
        assertThat(second.getDays()).isNull();
        assertThat(second.getIntent()).isEqualTo("mixed");
    }
}
