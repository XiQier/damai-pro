package com.damai.util;

import static com.damai.constant.Constant.GLIDE_LINE;

/**
 *
 * @description: 分割工具
 * @author: haibaraiii
 **/
public class SplitUtil {
    
    public static String[] toSplit(String str) {
        return str.split(GLIDE_LINE);
    }
}