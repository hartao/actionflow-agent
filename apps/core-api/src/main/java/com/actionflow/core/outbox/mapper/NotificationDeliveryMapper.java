package com.actionflow.core.outbox.mapper;

import com.actionflow.core.outbox.entity.NotificationDelivery;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** notification_deliveries 数据访问接口。 */
@Mapper
public interface NotificationDeliveryMapper extends BaseMapper<NotificationDelivery> {

    /** 按 event_id 幂等写入内部投递记录。 */
    @Insert("""
            INSERT INTO notification_deliveries (event_id, channel, recipient, title, content)
            VALUES (#{eventId}, #{channel}, #{recipient}, #{title}, #{content})
            ON CONFLICT (event_id) DO NOTHING
            """)
    int insertIgnore(NotificationDelivery delivery);

    /** 统计某事件的内部投递记录数。 */
    @Select("SELECT count(*) FROM notification_deliveries WHERE event_id = #{eventId}")
    int countByEventId(@Param("eventId") Long eventId);
}
