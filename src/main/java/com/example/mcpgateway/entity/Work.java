package com.example.mcpgateway.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableField;
import com.example.mcpgateway.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("work")
@Document(indexName = "work_index")
public class Work extends BaseEntity {
    private Long userId;
    private String title;

    @Field(type = FieldType.Text)
    private String content;

    private String coverUrl;
    private String tags;
    private Integer likeCount;
    private Integer commentCount;
    private Integer viewCount;
    private Integer shareCount;
    private Integer status;
    private Integer favoriteCount;

    @TableField(exist = false)
    private String username;

    @TableField(exist = false)
    private String nickname;

    @TableField(exist = false)
    private String avatar;
}
