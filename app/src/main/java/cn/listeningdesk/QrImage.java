package cn.listeningdesk;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.io.*;
import java.util.*;

final class QrImage {
    static String read(ContentResolver resolver, Uri uri) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream in = resolver.openInputStream(uri)) { BitmapFactory.decodeStream(in,null,options); }
        if (options.outWidth < 1 || options.outHeight < 1) throw new IOException("无法读取图片");
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth,options.outHeight)/options.inSampleSize > 2600) options.inSampleSize *= 2;
        Bitmap image;
        try (InputStream in = resolver.openInputStream(uri)) { image = BitmapFactory.decodeStream(in,null,options); }
        if (image == null) throw new IOException("图片格式不支持");
        int w=image.getWidth(), h=image.getHeight();
        int[] pixels = new int[w*h];
        try { image.getPixels(pixels,0,w,0,0,w,h); } finally { image.recycle(); }
        LuminanceSource source = new RGBLuminanceSource(w,h,pixels);
        Map<DecodeHintType,Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS,Collections.singletonList(BarcodeFormat.QR_CODE));
        hints.put(DecodeHintType.TRY_HARDER,true);
        for (LuminanceSource candidate : new LuminanceSource[]{source,source.invert()}) {
            try { return new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(candidate)),hints).getText(); }
            catch (NotFoundException ignored) {}
        }
        return null;
    }
}
