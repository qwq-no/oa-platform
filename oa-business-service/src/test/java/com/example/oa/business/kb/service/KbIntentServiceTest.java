package com.example.oa.business.kb.service;

import com.example.oa.business.kb.client.KbModelClient;
import com.example.oa.business.kb.support.KbModelException;
import com.example.oa.common.dto.KbIntentResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 意图路由（B59）：三态透传、无权限降级、判定失败降级。
 * <p>
 * 降级一律是 policy——这条口径是"判定挂了也不能把问答挂掉"的唯一防线。
 */
class KbIntentServiceTest {

    private static final List<String> ADMIN = List.of("kb:ask", "semantic:read");
    private static final List<String> PLAIN = List.of("kb:ask");

    private KbModelClient modelClient;
    private KbIntentService service;

    @BeforeEach
    void setUp() {
        modelClient = mock(KbModelClient.class);
        service = new KbIntentService(modelClient);
    }

    @Test
    @DisplayName("instance：透传抽到的人员参数")
    void instance_carriesParams() {
        KbIntentResponse response = new KbIntentResponse();
        response.setIntent("instance");
        response.setEmployeeNo("EMP9006");
        response.setDeptName("人事组");
        response.setDays(5);
        when(modelClient.intent(any())).thenReturn(response);

        KbIntentService.Decision decision = service.decide("人事组的员工请 5 天假谁批", ADMIN);

        assertThat(decision.intent()).isEqualTo("instance");
        assertThat(decision.instanceOnly()).isTrue();
        assertThat(decision.mixed()).isFalse();
        assertThat(decision.employeeNo()).isEqualTo("EMP9006");
        assertThat(decision.deptName()).isEqualTo("人事组");
        assertThat(decision.days()).isEqualTo(5);
        assertThat(decision.note()).isNull();
    }

    @Test
    @DisplayName("mixed：两段都有，标为 mixed 而不是 instance")
    void mixed_marked() {
        KbIntentResponse response = new KbIntentResponse();
        response.setIntent("mixed");
        response.setPolicyQuery("请假审批流程规定");
        when(modelClient.intent(any())).thenReturn(response);

        KbIntentService.Decision decision = service.decide("按规定我要找谁批", ADMIN);

        assertThat(decision.intent()).isEqualTo("mixed");
        assertThat(decision.mixed()).isTrue();
        assertThat(decision.instanceOnly()).isFalse();
        assertThat(decision.policyQuery()).isEqualTo("请假审批流程规定");
    }

    @Test
    @DisplayName("没有 semantic:read：直接 policy + 提示，一次模型都不调")
    void noPermission_degradesWithoutCallingModel() {
        KbIntentService.Decision decision = service.decide("人事组的员工请 5 天假谁批", PLAIN);

        assertThat(decision.intent()).isEqualTo("policy");
        assertThat(decision.note()).contains("无权查询人员数据");
        verify(modelClient, never()).intent(any());
    }

    @Test
    @DisplayName("模型调用失败：policy + degraded + 提示")
    void modelFailure_degrades() {
        when(modelClient.intent(any())).thenThrow(new KbModelException(
                KbModelException.Kind.UPSTREAM_5XX, "模型调用失败（HTTP 500）"));

        KbIntentService.Decision decision = service.decide("请假要提前几天", ADMIN);

        assertThat(decision.intent()).isEqualTo("policy");
        assertThat(decision.degraded()).isTrue();
        assertThat(decision.note()).isNotBlank();
    }

    @Test
    @DisplayName("intent 非法：policy + degraded（不按 instance 去碰人员数据）")
    void illegalIntent_degrades() {
        KbIntentResponse response = new KbIntentResponse();
        response.setIntent("weather");
        when(modelClient.intent(any())).thenReturn(response);

        KbIntentService.Decision decision = service.decide("今天天气怎么样", ADMIN);

        assertThat(decision.intent()).isEqualTo("policy");
        assertThat(decision.degraded()).isTrue();
    }
}
