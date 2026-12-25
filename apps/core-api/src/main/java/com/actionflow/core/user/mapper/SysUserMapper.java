package com.actionflow.core.user.mapper;

import com.actionflow.core.user.entity.SysUser;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 用户表数据访问接口。 */
@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {

    @Select("""
            SELECT id, username, password_hash, display_name, role, status, created_at, updated_at
            FROM sys_user
            WHERE username = #{username}
            """)
    /** 根据用户名查询用户，不存在时返回 null。 */
    SysUser findByUsername(@Param("username") String username);
}
