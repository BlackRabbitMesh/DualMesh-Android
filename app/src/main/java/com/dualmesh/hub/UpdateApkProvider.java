package com.dualmesh.hub;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;

public final class UpdateApkProvider extends ContentProvider {
    private File checked(Uri uri){
        if(!"/DualMesh-HUB.apk".equals(uri.getPath()))throw new IllegalArgumentException("Unknown update file");
        return new File(getContext().getCacheDir(),OfficialUpdates.APK);
    }
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri uri){checked(uri);return "application/vnd.android.package-archive";}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws java.io.FileNotFoundException {
        if(!"r".equals(mode))throw new java.io.FileNotFoundException("Read-only");
        return ParcelFileDescriptor.open(checked(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String order){
        File file=checked(uri);
        String[] columns=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
        MatrixCursor cursor=new MatrixCursor(columns);
        MatrixCursor.RowBuilder row=cursor.newRow();
        for(String value:columns)row.add(OpenableColumns.DISPLAY_NAME.equals(value)?file.getName():OpenableColumns.SIZE.equals(value)?file.length():null);
        return cursor;
    }
    @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues values,String where,String[] args){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String where,String[] args){throw new UnsupportedOperationException();}
}
