package com.damai.mapper;


import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.damai.entity.OrderProgram;

/**
 *
 * @description: 订单节目 mapper
 * @author: haibaraiii
 **/
public interface OrderProgramMapper extends BaseMapper<OrderProgram> {
    
    /**
     * 真实删除订单节目数据
     * @return 结果
     * */
    Integer relDelOrderProgram();
}