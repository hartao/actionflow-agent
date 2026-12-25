package com.actionflow.core.order.controller;

import com.actionflow.core.order.service.OrderQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 订单接口数据库异常脱敏测试。 */
@WebMvcTest(value = OrderController.class, properties = {"jwt.secret=0123456789abcdef0123456789abcdef0123456789abcdef", "jwt.issuer=actionflow-core-api-test"})
class OrderControllerExceptionTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderQueryService orderQueryService;

    @Test
    @WithMockUser(roles = "VIEWER")
    void shouldHideDatabaseFailureDetails() throws Exception {
        when(orderQueryService.getOrder("AF-DEMO-10001"))
                .thenThrow(new DataAccessResourceFailureException("simulated database outage"));

        mockMvc.perform(get("/api/orders/AF-DEMO-10001"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("Internal server error"))
                .andExpect(content().string(not(containsString("simulated database outage"))));
    }
}
