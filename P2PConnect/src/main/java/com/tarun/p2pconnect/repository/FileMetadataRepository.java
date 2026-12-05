package com.tarun.p2pconnect.repository;

import com.tarun.p2pconnect.entity.FileMetadata;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FileMetadataRepository extends JpaRepository<FileMetadata, Long> {
}
