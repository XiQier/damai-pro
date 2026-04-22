package com.damai.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 *
 * @description: 实体
 * @author: haibaraiii
 **/
@Data
public class ExecuteExceptionMessageDto {

    @NotNull
    private Long messageId;
}