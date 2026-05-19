package com.example.mcpgateway.dto;

import lombok.Data;

@Data
public class WorkVO {
    private Long id;
    private Long userId;
    private String username;
    private String nickname;
    private String title;
    private String content;
    private String coverUrl;
    private String tags;
    private Integer likeCount;
    private Integer favoriteCount;
    private Integer commentCount;
    private Integer viewCount;
    private Integer status;
    private Boolean isLiked;
    private Boolean isFavorited;
    private String avatar;
    private String previewUrl;
    private String openUrl;
    private String runtimeType;
    private String createdTime;
    private String updatedTime;
}
