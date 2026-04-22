package com.damai.simulation.module;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 *
 * @description: 用户登录结果
 * @author: haibaraiii
 **/
@EqualsAndHashCode(callSuper = true)
@Data
public class CreateProgramOrderResultModule extends ApiResponseModule{

    private String data;
}