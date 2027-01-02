package com.ragkb.dto;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * Internal document row including storage_path (not exposed in API responses).
 * Also the MyBatis-Plus entity for the MySQL document table; ids are UUIDs assigned by the
 * application (IdType.INPUT).
 */
@TableName("document")
public class DocumentRecord {

    @TableId(value = "id", type = IdType.INPUT)
    private String id;
    private String kbId;
    private String filename;
    private String mimeType;
    private long sizeBytes;
    private String storagePath;
    private String status;
    private String errorMessage;
    private long chunkCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public DocumentResponse toResponse() {
        DocumentResponse response = new DocumentResponse();
        response.setId(id);
        response.setKbId(kbId);
        response.setFilename(filename);
        response.setMimeType(mimeType);
        response.setSizeBytes(sizeBytes);
        response.setStatus(status);
        response.setErrorMessage(errorMessage);
        response.setChunkCount(chunkCount);
        response.setCreatedAt(createdAt);
        return response;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getKbId() {
        return kbId;
    }

    public void setKbId(String kbId) {
        this.kbId = kbId;
    }

    public String getFilename() {
        return filename;
    }

    public void setFilename(String filename) {
        this.filename = filename;
    }

    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(long sizeBytes) {
        this.sizeBytes = sizeBytes;
    }

    public String getStoragePath() {
        return storagePath;
    }

    public void setStoragePath(String storagePath) {
        this.storagePath = storagePath;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public long getChunkCount() {
        return chunkCount;
    }

    public void setChunkCount(long chunkCount) {
        this.chunkCount = chunkCount;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
