package com.damai.exception;

import lombok.Data;

/**
 *
 * @description: 参数错误
 * @author: haibaraiii
 **/
@Data
public class ArgumentError {
	
	private String argumentName;
	
	private String message;
}