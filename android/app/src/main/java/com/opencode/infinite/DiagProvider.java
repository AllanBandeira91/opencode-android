package com.opencode.infinite;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Provider mínimo (sem androidx/FileProvider) p/ compartilhar o arquivo
 * de diagnóstico: serve SOMENTE arquivos de cacheDir/diagnostics, em
 * leitura, via content://com.opencode.infinite.diag/<nome>.
 * Exported=false + grantUriPermissions: só quem recebe o Intent de
 * compartilhamento (FLAG_GRANT_READ_URI_PERMISSION) consegue ler, e só
 * o arquivo nomeado na URI. Nome validado contra path traversal.
 */
public class DiagProvider extends ContentProvider {
    static final String AUTHORITY = "com.opencode.infinite.diag";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        if (mode != null && !"r".equals(mode) && !"rt".equals(mode)) {
            throw new FileNotFoundException("somente leitura: " + uri);
        }
        File file = resolve(uri);
        if (file == null || !file.isFile()) {
            throw new FileNotFoundException("não encontrado: " + uri);
        }
        return ParcelFileDescriptor.open(
                file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    /** cacheDir/diagnostics/<último segmento>, sem escapar do diretório. */
    private File resolve(Uri uri) {
        try {
            if (getContext() == null
                    || !AUTHORITY.equals(uri.getAuthority())) {
                return null;
            }
            String name = uri.getLastPathSegment();
            if (name == null || name.isEmpty() || name.contains("/")
                    || name.contains("\\") || name.contains("..")) {
                return null;
            }
            File dir = new File(getContext().getCacheDir(), "diagnostics");
            File file = new File(dir, name);
            String dirPath = dir.getCanonicalPath();
            if (!file.getCanonicalPath().startsWith(dirPath + File.separator)) {
                return null;
            }
            return file;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public String getType(Uri uri) {
        return "text/plain";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection,
                      String[] selectionArgs) {
        return 0;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }
}
