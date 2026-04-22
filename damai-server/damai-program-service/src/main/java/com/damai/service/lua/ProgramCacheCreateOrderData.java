package com.damai.service.lua;

import com.damai.domain.PurchaseSeat;
import lombok.Data;

import java.util.List;

/**
 *
 * @description: 节目缓存更新 实体
* @author: haibaraiii
 **/
@Data
public class ProgramCacheCreateOrderData {

    private Integer code;
    
    private List<PurchaseSeat> purchaseSeatList;
}