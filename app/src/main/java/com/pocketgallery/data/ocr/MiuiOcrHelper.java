package com.pocketgallery.data.ocr;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.Point;
import android.media.ExifInterface;
import dalvik.system.DexClassLoader;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Root helper for the opt-in MIUI system OCR engine.
 *
 * Run inside `app_process` as root (from the app's own dex via CLASSPATH) so
 * it can load the system-bundled MIUI ContentExtension Paddle OCR models and
 * native libraries without extracting them into the app process. It speaks a
 * tiny line protocol over stdin/stdout: one image path in, normalized OCR
 * fragments out. Paddle/assetManager logs go to stderr and never mix with the
 * protocol stream.
 */
public final class MiuiOcrHelper {
    private static final String[] NEEDED_LIBS = {
            "libc++_shared.so",
            "libpaddle_light_api_shared.so",
            "libNative.so",
    };
    private static final int MAX_BITMAP_SIDE = 4096;

    private MiuiOcrHelper() {}

    /** Minimal Context needed by MIUI TextRecognition: assets from its APK, cache dir, app context. */
    public static final class HostContext extends ContextWrapper {
        private final File cacheDir;
        private final AssetManager assets;

        HostContext(File cacheDir, AssetManager assets) {
            super(null);
            this.cacheDir = cacheDir;
            this.assets = assets;
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public File getCacheDir() {
            return cacheDir;
        }

        @Override
        public File getFilesDir() {
            return cacheDir;
        }

        @Override
        public AssetManager getAssets() {
            return assets;
        }

        @Override
        public String getPackageName() {
            return "com.miui.contentextension";
        }
    }

    public static void main(String[] args) {
        BufferedWriter out = new BufferedWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8));
        try {
            if (args.length < 2) {
                throw new IllegalArgumentException("usage: MiuiOcrHelper <system-apk> <work-dir>");
            }
            String systemApk = args[0];
            File workDir = new File(args[1]);
            if (!workDir.isDirectory() && !workDir.mkdirs()) {
                throw new IOException("cannot create work dir: " + workDir);
            }
            File libDir = new File(workDir, "lib");
            if (!libDir.isDirectory() && !libDir.mkdirs()) {
                throw new IOException("cannot create lib dir: " + libDir);
            }
            extractLibs(systemApk, libDir);

            File cacheDir = new File(workDir, "cache");
            if (!cacheDir.isDirectory() && !cacheDir.mkdirs()) {
                throw new IOException("cannot create cache dir: " + cacheDir);
            }

            AssetManager assets = createAssetManager(systemApk);
            HostContext context = new HostContext(cacheDir, assets);
            DexClassLoader loader = new DexClassLoader(
                    systemApk,
                    cacheDir.getAbsolutePath(),
                    libDir.getAbsolutePath(),
                    MiuiOcrHelper.class.getClassLoader());
            Class<?> recognitionClass = loader.loadClass("com.miui.mlkit.ocr.TextRecognition");
            Object recognizer = recognitionClass
                    .getMethod("getClient", Context.class)
                    .invoke(null, context);
            Class<?> recognizerClass = loader.loadClass("com.miui.mlkit.ocr.TextRecognizer");
            Method recognize = recognizerClass.getMethod("textRecognize", Bitmap.class);
            Class<?> textClass = loader.loadClass("com.miui.mlkit.ocr.OcrText");
            java.lang.reflect.Field labelField = textClass.getField("label");
            java.lang.reflect.Field confidenceField = textClass.getField("confidence");
            java.lang.reflect.Field languageField = textClass.getField("language");
            java.lang.reflect.Field pointsField = textClass.getField("points");

            out.write("READY\n");
            out.flush();

            BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            String line;
            while ((line = in.readLine()) != null) {
                if (line.isEmpty()) continue;
                if ("QUIT".equals(line)) break;
                if (!line.startsWith("IMG\t")) {
                    writeError(out, "unknown command");
                    continue;
                }
                String path = line.substring(4);
                try {
                    Bitmap bitmap = decodeUpright(path);
                    if (bitmap == null) {
                        writeError(out, "cannot decode image");
                        continue;
                    }
                    int width = bitmap.getWidth();
                    int height = bitmap.getHeight();
                    @SuppressWarnings("unchecked")
                    List<Object> results = (List<Object>) recognize.invoke(recognizer, bitmap);
                    bitmap.recycle();
                    if (results == null) results = new ArrayList<>();

                    out.write("RESULT\t" + width + "\t" + height + "\t" + results.size() + "\n");
                    for (Object item : results) {
                        String label = String.valueOf(labelField.get(item));
                        if (label == null || label.isEmpty()) continue;
                        float confidence = confidenceField.getFloat(item);
                        int language = languageField.getInt(item);
                        @SuppressWarnings("unchecked")
                        List<Point> points = (List<Point>) pointsField.get(item);
                        if (points == null || points.isEmpty()) continue;
                        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE;
                        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
                        for (Point p : points) {
                            if (p.x < minX) minX = p.x;
                            if (p.y < minY) minY = p.y;
                            if (p.x > maxX) maxX = p.x;
                            if (p.y > maxY) maxY = p.y;
                        }
                        float nx1 = clamp01(minX / (float) width);
                        float ny1 = clamp01(minY / (float) height);
                        float nx2 = clamp01(maxX / (float) width);
                        float ny2 = clamp01(maxY / (float) height);
                        String encoded = Base64.getEncoder().encodeToString(
                                label.getBytes(StandardCharsets.UTF_8));
                        out.write(String.format(
                                Locale.US,
                                "ITEM\t%s\t%.6f\t%d\t%.5f\t%.5f\t%.5f\t%.5f\n",
                                encoded, confidence, language, nx1, ny1, nx2, ny2));
                    }
                    out.write("END\n");
                    out.flush();
                } catch (Throwable t) {
                    writeError(out, t.getClass().getSimpleName() + ": " + t.getMessage());
                }
            }
            out.flush();
        } catch (Throwable t) {
            try {
                writeError(out, t.getClass().getSimpleName() + ": " + t.getMessage());
            } catch (Throwable ignored) {
                // nothing else we can do
            }
        }
    }

    private static void writeError(BufferedWriter out, String message) throws IOException {
        String safe = message == null ? "error" : message;
        String encoded = Base64.getEncoder().encodeToString(safe.getBytes(StandardCharsets.UTF_8));
        out.write("ERROR\t" + encoded + "\n");
        out.flush();
    }

    private static float clamp01(float value) {
        if (value < 0f) return 0f;
        if (value > 1f) return 1f;
        return value;
    }

    private static AssetManager createAssetManager(String apkPath) throws Exception {
        Class<?> cls = Class.forName("android.content.res.AssetManager");
        AssetManager manager = (AssetManager) cls.getDeclaredConstructor().newInstance();
        Method addAssetPath = cls.getDeclaredMethod("addAssetPath", String.class);
        addAssetPath.setAccessible(true);
        int cookie = (Integer) addAssetPath.invoke(manager, apkPath);
        if (cookie == 0) {
            throw new IOException("addAssetPath failed for " + apkPath);
        }
        return manager;
    }

    private static void extractLibs(String apkPath, File libDir) throws IOException {
        try (ZipFile zip = new ZipFile(apkPath)) {
            for (String name : NEEDED_LIBS) {
                ZipEntry entry = zip.getEntry("lib/arm64-v8a/" + name);
                if (entry == null) {
                    throw new IOException("missing native lib in system APK: " + name);
                }
                File target = new File(libDir, name);
                if (target.isFile() && target.length() == entry.getSize()) continue;
                File tmp = new File(libDir, name + ".tmp");
                try (InputStream in = zip.getInputStream(entry);
                     FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] buffer = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buffer)) >= 0) {
                        out.write(buffer, 0, n);
                    }
                }
                if (!tmp.renameTo(target)) {
                    try (DataInputStream in = new DataInputStream(new FileInputStream(tmp));
                         DataOutputStream out = new DataOutputStream(new FileOutputStream(target))) {
                        byte[] buffer = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(buffer)) >= 0) {
                            out.write(buffer, 0, n);
                        }
                    }
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }
            }
        }
    }

    private static Bitmap decodeUpright(String path) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sampleSize = 1;
        int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
        while (maxSide / sampleSize > MAX_BITMAP_SIDE) {
            sampleSize *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSize;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap decoded = BitmapFactory.decodeFile(path, options);
        if (decoded == null) return null;

        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try {
            ExifInterface exif = new ExifInterface(path);
            orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Throwable ignored) {
            // no EXIF is normal for screenshots and processed files
        }
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.setScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.setRotate(180f);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.setScale(1f, -1f);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.setRotate(90f);
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.setRotate(90f);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.setRotate(-90f);
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.setRotate(-90f);
                break;
            default:
                return decoded;
        }
        Bitmap upright = Bitmap.createBitmap(
                decoded,
                0,
                0,
                decoded.getWidth(),
                decoded.getHeight(),
                matrix,
                true);
        if (upright != decoded) decoded.recycle();
        return upright;
    }
}
