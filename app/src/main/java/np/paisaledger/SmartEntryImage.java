package np.paisaledger;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;

import androidx.annotation.RequiresApi;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

final class SmartEntryImage {
    private static final int MAX_EDGE = 2560;
    private static final int PREVIEW_EDGE = 640;

    record Attachment(Bitmap preview, byte[] jpeg) {}

    private SmartEntryImage() {}

    static Attachment read(ContentResolver resolver, Uri uri) throws IOException {
        Bitmap decoded = Build.VERSION.SDK_INT >= 28 ? decodeImage(resolver, uri) : decodeLegacy(resolver, uri);
        if (decoded == null) throw new IOException("Couldn’t open the image.");
        Bitmap image = decoded;
        try {
            if (decoded.hasAlpha()) {
                image = Bitmap.createBitmap(decoded.getWidth(), decoded.getHeight(), Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(image);
                canvas.drawColor(Color.WHITE);
                canvas.drawBitmap(decoded, 0, 0, null);
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (!image.compress(Bitmap.CompressFormat.JPEG, 88, bytes)) {
                throw new IOException("Couldn’t prepare the image.");
            }
            int width = image.getWidth();
            int height = image.getHeight();
            float scale = Math.min(1f, PREVIEW_EDGE / (float) Math.max(width, height));
            Bitmap preview = Bitmap.createScaledBitmap(image, Math.max(1, Math.round(width * scale)),
                Math.max(1, Math.round(height * scale)), true);
            if (preview == image) preview = image.copy(Bitmap.Config.ARGB_8888, false);
            if (preview == null) throw new IOException("Couldn’t prepare the preview.");
            return new Attachment(preview, bytes.toByteArray());
        } finally {
            if (image != decoded) image.recycle();
            decoded.recycle();
        }
    }

    @RequiresApi(28)
    private static Bitmap decodeImage(ContentResolver resolver, Uri uri) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri), (decoder, info, source) -> {
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int width = info.getSize().getWidth();
            int height = info.getSize().getHeight();
            if (Math.max(width, height) > MAX_EDGE) {
                float scale = MAX_EDGE / (float) Math.max(width, height);
                decoder.setTargetSize(Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)));
            }
        });
    }

    private static Bitmap decodeLegacy(ContentResolver resolver, Uri uri) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (var input = resolver.openInputStream(uri)) {
            BitmapFactory.decodeStream(input, null, options);
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > MAX_EDGE) {
            options.inSampleSize *= 2;
        }
        try (var input = resolver.openInputStream(uri)) {
            return BitmapFactory.decodeStream(input, null, options);
        }
    }
}
