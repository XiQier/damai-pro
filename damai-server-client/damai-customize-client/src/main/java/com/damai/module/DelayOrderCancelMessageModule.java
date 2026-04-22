package com.damai.module;

import lombok.Data;

/**
 *
 * @description: DelayOrderCancelMessageModule
 * @author: haibaraiii
 **/
@Data
public class DelayOrderCancelMessageModule {

    private Long messageTraceId;
    
    private Long messageId;
    
    private Long programId;
    
    private Long orderNumber;
}