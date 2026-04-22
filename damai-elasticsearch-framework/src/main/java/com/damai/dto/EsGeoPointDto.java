package com.damai.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 *
 * @description: elasticsearch GeoPoint
 * @author: haibaraiii
 **/
@Data
public class EsGeoPointDto {
    /**
     * 字段名
     * */
    private String paramName;
    /**
     * 纬度值
     * */
    private BigDecimal latitude;
    /**
     * 经度值
     * */
    private BigDecimal longitude;
    
    
}