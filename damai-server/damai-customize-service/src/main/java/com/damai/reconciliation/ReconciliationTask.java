package com.damai.reconciliation;

/**
 *
 * @description: 对账任务接口
 * @author: haibaraiii
 **/
@FunctionalInterface
public interface ReconciliationTask {
    
    /***
     * 执行任务
     */
    void run();
}