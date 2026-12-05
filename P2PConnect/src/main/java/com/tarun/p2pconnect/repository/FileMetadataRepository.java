package com.tarun.p2pconnect.repository;

import com.tarun.p2pconnect.entity.FileMetadata;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface FileMetadataRepository extends JpaRepository<FileMetadata, Long> {

    // Files that still have an object in cloud storage
    @Query("SELECT f FROM FileMetadata f WHERE f.s3ObjectKey IS NOT NULL AND f.storageDeletedAt IS NULL")
    List<FileMetadata> findStillInStorage();
}
