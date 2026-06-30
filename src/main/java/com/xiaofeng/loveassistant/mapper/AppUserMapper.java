package com.xiaofeng.loveassistant.mapper;

import com.xiaofeng.loveassistant.model.po.AppUser;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AppUserMapper {

    void insert(AppUser user);

    AppUser selectById(@Param("id") Long id);

    AppUser selectByUsername(@Param("username") String username);
}
