package com.damai.simulation.module;

import com.damai.vo.UserLoginVo;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 *
 * @description: 用户登录结果
 * @author: haibaraiii
 **/
@EqualsAndHashCode(callSuper = true)
@Data
public class UserLoginResultModule extends ApiResponseModule{

    private UserLoginVo data;
}