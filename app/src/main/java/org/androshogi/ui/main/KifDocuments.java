package org.androshogi.ui.main;

import org.androshogi.R;

import org.androshogi.kifu.KifTextCodec;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;

final class KifDocuments {
    private static final String TAG = "KifDocuments";
    static int write(Context context, Uri uri, String text, Charset charset) {
        int message;
        try {
            // Encode before opening the document; unsupported characters must not be replaced.
            byte[] data = KifTextCodec.encode(text, charset);
            try (OutputStream out = context.getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) {
                    throw new IOException("Cannot open document for writing");
                }
                out.write(data);
            }
            message = R.string.kifu_file_saved;
        } catch (CharacterCodingException e) {
            Log.w(TAG, "KIF contains characters unsupported by " + charset, e);
            message = R.string.kifu_file_encoding_failed;
        } catch (IOException | SecurityException e) {
            Log.w(TAG, "Cannot write KIF document " + uri, e);
            message = R.string.kifu_file_write_failed;
        }
        return message;
    }

    /**
     * Reads a selected or shared file as text on the I/O executor. KIF files are traditionally
     * Shift_JIS while .kifu files are UTF-8, so UTF-8 is tried first and Shift_JIS
     * is the fallback.
     */
    @Nullable
    static String read(Context context, Uri uri) {
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                bytes.write(buffer, 0, n);
            }
            return KifTextCodec.decode(bytes.toByteArray());
        } catch (IOException | SecurityException e) {
            Log.w(TAG, "Cannot read KIF document " + uri, e);
            return null;
        }
    }

}
