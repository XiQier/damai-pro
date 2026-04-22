package com.damai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.damai.entity.OrderTicketUserRecord;

/**
 *
 * @description: 购票人订单记录 mapper
 * @author: haibaraiii
 **/
public interface OrderTicketUserRecordMapper extends BaseMapper<OrderTicketUserRecord> {
    
    /**
     * 真实删除购票人订单记录数据
     * @return 结果
     * */
    Integer relDelOrderTicketUserRecord();

}