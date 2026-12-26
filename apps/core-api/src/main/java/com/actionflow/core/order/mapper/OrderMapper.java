package com.actionflow.core.order.mapper;

import com.actionflow.core.order.entity.Order;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 订单表数据访问接口。 */
@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    @Select("""
            SELECT id, order_no, customer_ref, item_summary, total_amount,
                   currency, status, ordered_at, delivered_at, version, created_at, updated_at
            FROM orders
            WHERE order_no = #{orderNo}
            """)
    /** 根据订单号查询订单，不存在时返回 null。 */
    Order findByOrderNo(@Param("orderNo") String orderNo);
}
