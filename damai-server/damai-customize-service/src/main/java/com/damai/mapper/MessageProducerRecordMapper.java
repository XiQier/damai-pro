package com.damai.mapper;


import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.damai.entity.MessageProducerRecord;
import org.apache.ibatis.annotations.Delete;

/**
 *
 * @description: 消息发送记录 mapper
* @author: haibaraiii
 **/
public interface MessageProducerRecordMapper extends BaseMapper<MessageProducerRecord> {
    
    /** 
     * 删除所有记录 
     * @return Integer 结果
     * */
    @Delete("DELETE FROM d_message_producer_record")
    Integer delete();
}