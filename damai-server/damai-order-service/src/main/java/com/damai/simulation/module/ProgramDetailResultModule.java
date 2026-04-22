package com.damai.simulation.module;

import com.damai.vo.ProgramVo;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 *
 * @description: 用户登录结果
 * @author: haibaraiii
 **/
@EqualsAndHashCode(callSuper = true)
@Data
public class ProgramDetailResultModule extends ApiResponseModule{

    private ProgramVo data;
}