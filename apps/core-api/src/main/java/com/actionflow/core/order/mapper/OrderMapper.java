package com.actionflow.core.order.mapper;

import com.actionflow.core.order.entity.Order;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 订单表数据访问接口。 */
@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    /** 根据订单号查询订单，不存在时返回 null。 */
    @Select("""
            SELECT id, order_no, customer_ref, item_summary, total_amount,
                   currency, status, ordered_at, delivered_at, version, created_at, updated_at
            FROM orders
            WHERE order_no = #{orderNo}
            """)
    Order findByOrderNo(@Param("orderNo") String orderNo);

    /** 在事务内查询并锁定订单行，防止并发申请重复占用退款额度。 */
    @Select("""
            SELECT id, order_no, customer_ref, item_summary, total_amount,
                   currency, status, ordered_at, delivered_at, version, created_at, updated_at
            FROM orders
            WHERE order_no = #{orderNo}
            FOR UPDATE
            """)
    Order findByOrderNoForUpdate(@Param("orderNo") String orderNo);
}
