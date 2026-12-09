package com.example.oa.business.support;

import com.example.oa.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** B61 状态机：合法/非法迁移 + 终态判定。 */
class LeaveStateMachineTest {

    @Test
    void pending_to_approved_allowed() {
        assertTrue(LeaveStateMachine.canTransit("pending", "approved"));
        LeaveStateMachine.assertCanTransit("pending", "approved");
    }

    @Test
    void pending_to_closed_rejected_with_message() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> LeaveStateMachine.assertCanTransit("pending", "closed"));
        assertEquals("非法状态迁移：pending → closed", e.getMsg());
    }

    @Test
    void approved_to_cancelled_and_closed_allowed() {
        assertTrue(LeaveStateMachine.canTransit("approved", "cancelled"));
        assertTrue(LeaveStateMachine.canTransit("approved", "closed"));
    }

    @Test
    void terminal_states_have_no_exit() {
        for (String terminal : new String[]{"rejected", "cancelled", "closed"}) {
            assertTrue(LeaveStateMachine.isTerminal(terminal), terminal + " 应为终态");
            for (String to : new String[]{"pending", "approved", "rejected", "cancelled", "closed"}) {
                assertFalse(LeaveStateMachine.canTransit(terminal, to), terminal + " → " + to + " 不应允许");
            }
        }
    }

    @Test
    void unknown_or_null_status_rejected() {
        assertFalse(LeaveStateMachine.canTransit("effective", "approved"));
        assertFalse(LeaveStateMachine.canTransit(null, "approved"));
        assertThrows(BusinessException.class, () -> LeaveStateMachine.assertCanTransit("effective", "approved"));
    }
}
