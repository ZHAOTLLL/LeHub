package com.example.mcpgateway.entity;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

import java.time.LocalDateTime;

@Data
@Document(indexName = "project_code_chunk_index")
public class ProjectCodeChunk {

    @Id
    private String id;

    @Field(type = FieldType.Long)
    private Long workId;

    @Field(type = FieldType.Keyword)
    private String projectKey;

    @Field(type = FieldType.Keyword)
    private String sourceType;

    @Field(type = FieldType.Keyword)
    private String runtimeType;

    @Field(type = FieldType.Text)
    private String filePath;

    @Field(type = FieldType.Text)
    private String fileName;

    @Field(type = FieldType.Keyword)
    private String extension;

    @Field(type = FieldType.Keyword)
    private String language;

    @Field(type = FieldType.Keyword)
    private String category;

    @Field(type = FieldType.Integer)
    private Integer chunkIndex;

    @Field(type = FieldType.Integer)
    private Integer startLine;

    @Field(type = FieldType.Integer)
    private Integer endLine;

    @Field(type = FieldType.Text)
    private String symbols;

    @Field(type = FieldType.Text)
    private String content;

    @Field(type = FieldType.Keyword)
    private String sha256;

    @Field(type = FieldType.Date)
    private LocalDateTime indexedAt;
}
