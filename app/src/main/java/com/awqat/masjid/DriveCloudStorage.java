package com.awqat.masjid;

import java.io.File;
import java.io.IOException;

interface DriveCloudStorage {
    String accountId() throws IOException;
    default DriveProfile profile() throws IOException { return new DriveProfile(accountId(), "", "", ""); }
    DriveAppData.Record find() throws IOException;
    DriveAppData.Record get(String id) throws IOException;
    String newId() throws IOException;
    void download(DriveAppData.Record record, File destination) throws IOException;
    DriveAppData.Record create(String id, File archive, BackupArchive.Header header) throws IOException;
    DriveAppData.Record write(DriveAppData.Record existing, File archive, BackupArchive.Header header) throws IOException;
}
