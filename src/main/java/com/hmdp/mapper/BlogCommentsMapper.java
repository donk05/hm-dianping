package com.hmdp.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hmdp.dto.CommentReplyCountDTO;
import com.hmdp.entity.BlogComments;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
public interface BlogCommentsMapper extends BaseMapper<BlogComments> {

    List<CommentReplyCountDTO> selectReplyCountsByParentIds(@Param("parentIds") List<Long> parentIds);

    List<BlogComments> selectPreviewRepliesByParentIds(@Param("parentIds") List<Long> parentIds,
                                                       @Param("limit") int limit);
}
