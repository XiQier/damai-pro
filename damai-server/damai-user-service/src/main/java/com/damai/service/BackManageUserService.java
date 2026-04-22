package com.damai.service;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.alibaba.fastjson2.JSON;
import com.damai.dto.BackManageLoginDto;
import com.damai.exception.DaMaiFrameException;
import com.damai.properties.BackManageProperties;
import com.damai.vo.BackManageLoginVo;
import com.damai.vo.BackManageUserDetailVo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 *
 * @description: 后台管理登录 service
 * @author: haibaraiii
 **/
@Service
public class BackManageUserService {
    
    @Autowired
    private BackManageProperties backManageProperties;
    

    public BackManageLoginVo login(BackManageLoginDto backManageLoginDto){
        //验证用户信息
        verifyUser(backManageLoginDto);
        //登录
        StpUtil.login(backManageLoginDto.getUsername());
        SaSession session = StpUtil.getSession();
        BackManageUserDetailVo backManageUserDetailVo = new BackManageUserDetailVo();
        backManageUserDetailVo.setUserId("1");
        backManageUserDetailVo.setHomePath("/");
        backManageUserDetailVo.setRealName("haibaraiii");
        backManageUserDetailVo.setDesc("javaup@yeah.net");
        backManageUserDetailVo.setUsername(backManageLoginDto.getUsername());
        backManageUserDetailVo.setAvatar("https://multimedia-javaup.cn/%E5%A4%A7%E9%BA%A6pro/dog.png");
        session.set("userDetail", JSON.toJSONString(backManageUserDetailVo));
        BackManageLoginVo backManageLoginVo = new BackManageLoginVo();
        backManageLoginVo.setId("1");
        backManageLoginVo.setRealName("haibaraiii");
        backManageLoginVo.setUsername(backManageLoginDto.getUsername());
        backManageLoginVo.setPassword(backManageLoginDto.getPassword());
        backManageLoginVo.setAccessToken(StpUtil.getTokenValue());
        return backManageLoginVo;
    }
    
    public BackManageUserDetailVo userInfo() {
        Object userDetailObj = StpUtil.getSession().get("userDetail");
        if (userDetailObj == null) {
            throw new DaMaiFrameException("用户未登录或登录已过期");
        }
        return JSON.parseObject(String.valueOf(userDetailObj), BackManageUserDetailVo.class);
    }
    
    public void verifyUser(BackManageLoginDto backManageLoginDto){
        if (!backManageProperties.getUsername().equals(backManageLoginDto.getUsername())) {
            throw new DaMaiFrameException("用户名错误");
        }
        if (!backManageProperties.getPassword().equals(backManageLoginDto.getPassword())) {
            throw new DaMaiFrameException("用户密码错误");
        }
    }
}