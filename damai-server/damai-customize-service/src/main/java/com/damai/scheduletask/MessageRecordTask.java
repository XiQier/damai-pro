package com.damai.scheduletask;

import com.damai.BusinessThreadPool;
import com.damai.service.MessageRecordService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 *
 * @description: 消息记录对账定时任务
 * @author: haibaraiii
 **/
@Slf4j
@Component
public class MessageRecordTask {
    
    @Autowired
    private MessageRecordService messageRecordService;

    @Scheduled(cron = "0 0/1 * * * ? ")
    public void reconciliationTask(){
        BusinessThreadPool.execute( () -> {
            messageRecordService.executeReconciliationTask();
        });
    }
}