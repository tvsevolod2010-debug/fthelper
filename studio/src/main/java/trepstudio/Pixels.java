package trepstudio;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** Массивы пикселей: сжатие в строку и смена размера. */
final class Pixels {
    static final int MAX = 256;

    static String pack(int[] pixels) {
        ByteBuffer bytes = ByteBuffer.allocate(pixels.length * 4);
        for (int p : pixels) bytes.putInt(p);
        return pack(bytes.array());
    }

    static String pack(byte[] data) {
        Deflater deflater = new Deflater(9);
        deflater.setInput(data);
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] part = new byte[1024];
        while (!deflater.finished()) out.write(part, 0, deflater.deflate(part));
        deflater.end();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
    }

    static int[] unpack(String text, int count) {
        byte[] bytes = unpackBytes(text, count * 4);
        if (bytes == null || bytes.length != count * 4) return null;
        int[] pixels = new int[count];
        ByteBuffer.wrap(bytes).asIntBuffer().get(pixels);
        return pixels;
    }

    /** max защищает от строки, которая распаковывается в гигабайты. */
    static byte[] unpackBytes(String text, int max) {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(Base64.getUrlDecoder().decode(text));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] part = new byte[4096];
            while (!inflater.finished()) {
                int n = inflater.inflate(part);
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) return null;
                out.write(part, 0, n);
                if (out.size() > max) return null;
            }
            return out.toByteArray();
        } catch (DataFormatException | IllegalArgumentException e) {
            return null;
        } finally {
            inflater.end();
        }
    }

    /** Без размытия: пиксель-арт остаётся чётким. */
    static int[] resize(int[] from, int w, int h, int toW, int toH) {
        if (w == toW && h == toH) return from.clone();
        int[] to = new int[toW * toH];
        for (int y = 0; y < toH; y++) {
            for (int x = 0; x < toW; x++) {
                to[y * toW + x] = from[(y * h / toH) * w + x * w / toW];
            }
        }
        return to;
    }

    /** Уменьшает большую картинку усреднением, чтобы не терять детали. */
    static int[] shrink(int[] from, int w, int h, int toW, int toH, boolean soft) {
        if (toW >= w || toH >= h) return resize(from, w, h, toW, toH);
        int[] to = new int[toW * toH];
        for (int y = 0; y < toH; y++) {
            for (int x = 0; x < toW; x++) {
                int x0 = x * w / toW;
                int x1 = Math.max(x0 + 1, (x + 1) * w / toW);
                int y0 = y * h / toH;
                int y1 = Math.max(y0 + 1, (y + 1) * h / toH);
                long a = 0, r = 0, g = 0, b = 0;
                for (int py = y0; py < y1; py++) {
                    for (int px = x0; px < x1; px++) {
                        int c = from[py * w + px];
                        int ca = c >>> 24;
                        a += ca;
                        r += (long) (c >> 16 & 255) * ca;
                        g += (long) (c >> 8 & 255) * ca;
                        b += (long) (c & 255) * ca;
                    }
                }
                int n = (x1 - x0) * (y1 - y0);
                if (a == 0) continue;
                int color = Color.rgb((int) (r / a), (int) (g / a), (int) (b / a));
                // Полупрозрачных краёв у предметов не бывает: либо пиксель есть, либо нет
                if (soft) to[y * toW + x] = Color.withAlpha(color, (int) (a / n));
                else if (a / n >= 110) to[y * toW + x] = color;
            }
        }
        return to;
    }

    /**
     * Подгоняет столбик кадров под другой столбик: размер кадра меняется, а кадры идут по кругу.
     * frame и toFrame это высота одного кадра.
     */
    static int[] fitFrames(int[] from, int w, int h, int frame, int toW, int toH, int toFrame, boolean soft) {
        int count = Math.max(1, h / frame);
        int[] to = new int[toW * toH];
        for (int i = 0; i * toFrame < toH; i++) {
            int start = i % count * frame * w;
            int[] one = java.util.Arrays.copyOfRange(from, start, start + frame * w);
            int[] fit = shrink(one, w, frame, toW, toFrame, soft);
            System.arraycopy(fit, 0, to, i * toFrame * toW, toFrame * toW);
        }
        return to;
    }

    enum Trim { NONE, SWORD, LOW, SMALL }

    /** Укорачивает меч, опускает огонь или уменьшает предмет. amount от 0 до 100. */
    static int[] trim(int[] from, int w, int h, int frame, Trim kind, int amount) {
        if (kind == Trim.NONE || amount <= 0) return from;
        int[] to = new int[from.length];
        for (int i = 0; i < from.length; i++) {
            int x = i % w;
            int y = i / w % frame;
            int top = i / w - y; // начало кадра
            int sx = x;
            int sy = y;
            switch (kind) {
                case SWORD -> { // вырезаем середину клинка, рукоять и острие остаются
                    int cut = Math.round(w * 0.4f * amount / 100f);
                    if (x + frame - 1 - y >= w * 0.92f) {
                        sx = x + cut;
                        sy = y - cut;
                    }
                }
                case LOW -> sy = y - Math.round(frame * 0.75f * amount / 100f);
                default -> { // уменьшаем к середине нижнего края
                    float k = 1 - 0.6f * amount / 100f;
                    sx = Math.round((x + 0.5f - w / 2f) / k + w / 2f - 0.5f);
                    sy = Math.round((y + 0.5f - frame) / k + frame - 0.5f);
                }
            }
            if (sx >= 0 && sy >= 0 && sx < w && sy < frame) to[i] = from[(top + sy) * w + sx];
        }
        return to;
    }

    private Pixels() {}
}
