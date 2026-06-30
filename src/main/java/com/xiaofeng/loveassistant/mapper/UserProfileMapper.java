package com.xiaofeng.loveassistant.mapper;

import com.xiaofeng.loveassistant.model.po.UserProfile;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface UserProfileMapper {

    UserProfile selectByUserId(@Param("userId") String userId);

    void upsert(UserProfile profile);
}
