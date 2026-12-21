package dev.omatheusmesmo.ahem.application.security;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Pure Java ISO/IEC 18004 QR code encoder (Byte mode, Error Correction Level M, Versions 1 to 10)
 * that emits inline SVG without any {@code java.awt} or external dependencies.
 */
public final class QrSvgGenerator {

    private static final int QUIET_ZONE = 4;

    private static final int[] TOTAL_CODEWORDS = {
            0, 26, 44, 70, 100, 134, 172, 196, 242, 292, 346
    };
    private static final int[] EC_CODEWORDS_PER_BLOCK = {
            0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26
    };
    private static final int[] NUM_BLOCKS = {
            0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5
    };
    private static final int[][] ALIGNMENT_POSITIONS = {
            {},
            {},
            { 6, 18 },
            { 6, 22 },
            { 6, 26 },
            { 6, 30 },
            { 6, 34 },
            { 6, 22, 38 },
            { 6, 24, 42 },
            { 6, 26, 46 },
            { 6, 28, 50 }
    };

    private QrSvgGenerator() {
    }

    public static String toSvg(String text) {
        boolean[][] modules = encode(text);
        int size = modules.length;
        int viewSize = size + QUIET_ZONE * 2;
        StringBuilder path = new StringBuilder();
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (modules[y][x]) {
                    path.append('M').append(x + QUIET_ZONE).append(',').append(y + QUIET_ZONE)
                            .append("h1v1h-1z");
                }
            }
        }
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" class=\"qr-svg\" viewBox=\"0 0 "
                + viewSize + " " + viewSize
                + "\" shape-rendering=\"crispEdges\" role=\"img\" aria-label=\"TOTP QR code\">"
                + "<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>"
                + "<path fill=\"#1d1522\" d=\"" + path + "\"/>"
                + "</svg>";
    }

    public static boolean[][] encode(String text) {
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        int version = selectVersion(payload.length);
        int size = version * 4 + 17;
        byte[] dataCodewords = encodeData(payload, version);
        byte[] allCodewords = addEccAndInterleave(dataCodewords, version);

        boolean[][] modules = new boolean[size][size];
        boolean[][] isFunction = new boolean[size][size];
        drawFunctionPatterns(modules, isFunction, version);
        drawCodewords(modules, isFunction, allCodewords);

        int bestMask = 0;
        int minPenalty = Integer.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            applyMask(modules, isFunction, mask);
            drawFormatBits(modules, isFunction, mask);
            int penalty = penaltyScore(modules);
            if (penalty < minPenalty) {
                minPenalty = penalty;
                bestMask = mask;
            }
            applyMask(modules, isFunction, mask);
        }
        applyMask(modules, isFunction, bestMask);
        drawFormatBits(modules, isFunction, bestMask);
        return modules;
    }

    private static int selectVersion(int byteLength) {
        for (int version = 1; version <= 10; version++) {
            int dataCodewords = TOTAL_CODEWORDS[version] - EC_CODEWORDS_PER_BLOCK[version] * NUM_BLOCKS[version];
            int countBits = version <= 9 ? 8 : 16;
            int capacityBits = dataCodewords * 8;
            int requiredBits = 4 + countBits + byteLength * 8;
            if (requiredBits <= capacityBits) {
                return version;
            }
        }
        throw new IllegalArgumentException("Payload too long for QR versions 1 to 10: " + byteLength + " bytes");
    }

    private static byte[] encodeData(byte[] payload, int version) {
        int dataCodewords = TOTAL_CODEWORDS[version] - EC_CODEWORDS_PER_BLOCK[version] * NUM_BLOCKS[version];
        int capacityBits = dataCodewords * 8;
        BitBuffer bits = new BitBuffer(capacityBits);
        bits.append(0b0100, 4);
        bits.append(payload.length, version <= 9 ? 8 : 16);
        for (byte b : payload) {
            bits.append(b & 0xFF, 8);
        }
        int terminator = Math.min(4, capacityBits - bits.length);
        bits.append(0, terminator);
        while (bits.length % 8 != 0) {
            bits.append(0, 1);
        }
        int padByte = 0xEC;
        while (bits.length < capacityBits) {
            bits.append(padByte, 8);
            padByte = padByte == 0xEC ? 0x11 : 0xEC;
        }
        return bits.toBytes();
    }

    private static byte[] addEccAndInterleave(byte[] data, int version) {
        int numBlocks = NUM_BLOCKS[version];
        int ecLen = EC_CODEWORDS_PER_BLOCK[version];
        int totalCodewords = TOTAL_CODEWORDS[version];
        int numShortBlocks = numBlocks - (totalCodewords % numBlocks);
        int shortBlockLen = totalCodewords / numBlocks;

        byte[] rsDiv = reedSolomonDivisor(ecLen);
        byte[][] blocks = new byte[numBlocks][];
        int offset = 0;
        for (int i = 0; i < numBlocks; i++) {
            int dataLen = shortBlockLen - ecLen + (i < numShortBlocks ? 0 : 1);
            byte[] dat = Arrays.copyOfRange(data, offset, offset + dataLen);
            offset += dataLen;
            byte[] ecc = reedSolomonRemainder(dat, rsDiv);
            blocks[i] = new byte[shortBlockLen + 1];
            System.arraycopy(dat, 0, blocks[i], 0, dat.length);
            System.arraycopy(ecc, 0, blocks[i], shortBlockLen - ecLen + 1, ecc.length);
        }

        byte[] result = new byte[totalCodewords];
        int idx = 0;
        int maxDataLen = shortBlockLen - ecLen + 1;
        for (int i = 0; i < maxDataLen; i++) {
            for (int j = 0; j < numBlocks; j++) {
                if (i != shortBlockLen - ecLen || j >= numShortBlocks) {
                    result[idx++] = blocks[j][i];
                }
            }
        }
        for (int i = 0; i < ecLen; i++) {
            for (int j = 0; j < numBlocks; j++) {
                result[idx++] = blocks[j][maxDataLen + i];
            }
        }
        return result;
    }

    private static byte[] reedSolomonDivisor(int degree) {
        byte[] result = new byte[degree];
        result[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < result.length; j++) {
                result[j] = (byte) gfMultiply(result[j] & 0xFF, root);
                if (j + 1 < result.length) {
                    result[j] ^= result[j + 1];
                }
            }
            root = gfMultiply(root, 0x02);
        }
        return result;
    }

    private static byte[] reedSolomonRemainder(byte[] data, byte[] divisor) {
        byte[] result = new byte[divisor.length];
        for (byte b : data) {
            int factor = (b ^ result[0]) & 0xFF;
            System.arraycopy(result, 1, result, 0, result.length - 1);
            result[result.length - 1] = 0;
            for (int i = 0; i < result.length; i++) {
                result[i] ^= (byte) gfMultiply(divisor[i] & 0xFF, factor);
            }
        }
        return result;
    }

    private static int gfMultiply(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z;
    }

    private static void drawFunctionPatterns(boolean[][] modules, boolean[][] isFunction, int version) {
        int size = modules.length;
        for (int i = 0; i < size; i++) {
            setFunctionModule(modules, isFunction, 6, i, i % 2 == 0);
            setFunctionModule(modules, isFunction, i, 6, i % 2 == 0);
        }
        drawFinderPattern(modules, isFunction, 3, 3);
        drawFinderPattern(modules, isFunction, size - 4, 3);
        drawFinderPattern(modules, isFunction, 3, size - 4);

        int[] align = ALIGNMENT_POSITIONS[version];
        for (int i = 0; i < align.length; i++) {
            for (int j = 0; j < align.length; j++) {
                if ((i == 0 && j == 0) || (i == 0 && j == align.length - 1) || (i == align.length - 1 && j == 0)) {
                    continue;
                }
                drawAlignmentPattern(modules, isFunction, align[i], align[j]);
            }
        }
        drawFormatBits(modules, isFunction, 0);
        if (version >= 7) {
            drawVersionBits(modules, isFunction, version);
        }
    }

    private static void drawFinderPattern(boolean[][] modules, boolean[][] isFunction, int cx, int cy) {
        int size = modules.length;
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx;
                int y = cy + dy;
                if (x >= 0 && x < size && y >= 0 && y < size) {
                    int dist = Math.max(Math.abs(dx), Math.abs(dy));
                    setFunctionModule(modules, isFunction, x, y, dist != 2 && dist != 4);
                }
            }
        }
    }

    private static void drawAlignmentPattern(boolean[][] modules, boolean[][] isFunction, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                setFunctionModule(modules, isFunction, cx + dx, cy + dy, dist != 1);
            }
        }
    }

    private static void drawFormatBits(boolean[][] modules, boolean[][] isFunction, int mask) {
        int size = modules.length;
        int data = (0b00 << 3) | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) {
            rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        }
        int bits = ((data << 10) | rem) ^ 0x5412;

        for (int i = 0; i <= 5; i++) {
            setFunctionModule(modules, isFunction, 8, i, ((bits >>> i) & 1) != 0);
        }
        setFunctionModule(modules, isFunction, 8, 7, ((bits >>> 6) & 1) != 0);
        setFunctionModule(modules, isFunction, 8, 8, ((bits >>> 7) & 1) != 0);
        setFunctionModule(modules, isFunction, 7, 8, ((bits >>> 8) & 1) != 0);
        for (int i = 9; i < 15; i++) {
            setFunctionModule(modules, isFunction, 14 - i, 8, ((bits >>> i) & 1) != 0);
        }

        for (int i = 0; i < 8; i++) {
            setFunctionModule(modules, isFunction, size - 1 - i, 8, ((bits >>> i) & 1) != 0);
        }
        for (int i = 8; i < 15; i++) {
            setFunctionModule(modules, isFunction, 8, size - 15 + i, ((bits >>> i) & 1) != 0);
        }
        setFunctionModule(modules, isFunction, 8, size - 8, true);
    }

    private static void drawVersionBits(boolean[][] modules, boolean[][] isFunction, int version) {
        int size = modules.length;
        int rem = version;
        for (int i = 0; i < 12; i++) {
            rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
        }
        int bits = (version << 12) | rem;
        for (int i = 0; i < 18; i++) {
            boolean bit = ((bits >>> i) & 1) != 0;
            int a = size - 11 + (i % 3);
            int b = i / 3;
            setFunctionModule(modules, isFunction, a, b, bit);
            setFunctionModule(modules, isFunction, b, a, bit);
        }
    }

    private static void drawCodewords(boolean[][] modules, boolean[][] isFunction, byte[] codewords) {
        int size = modules.length;
        int bitIndex = 0;
        int totalBits = codewords.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) {
                right = 5;
            }
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? size - 1 - vert : vert;
                    if (!isFunction[y][x] && bitIndex < totalBits) {
                        modules[y][x] = ((codewords[bitIndex >>> 3] >>> (7 - (bitIndex & 7))) & 1) != 0;
                        bitIndex++;
                    }
                }
            }
        }
    }

    private static void applyMask(boolean[][] modules, boolean[][] isFunction, int mask) {
        int size = modules.length;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (isFunction[y][x]) {
                    continue;
                }
                boolean invert = switch (mask) {
                    case 0 -> (x + y) % 2 == 0;
                    case 1 -> y % 2 == 0;
                    case 2 -> x % 3 == 0;
                    case 3 -> (x + y) % 3 == 0;
                    case 4 -> (x / 3 + y / 2) % 2 == 0;
                    case 5 -> (x * y) % 2 + (x * y) % 3 == 0;
                    case 6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0;
                    case 7 -> ((x + y) % 2 + (x * y) % 3) % 2 == 0;
                    default -> false;
                };
                if (invert) {
                    modules[y][x] = !modules[y][x];
                }
            }
        }
    }

    private static int penaltyScore(boolean[][] modules) {
        int size = modules.length;
        int result = 0;
        for (int y = 0; y < size; y++) {
            boolean runColor = false;
            int runX = 0;
            for (int x = 0; x < size; x++) {
                if (modules[y][x] == runColor) {
                    runX++;
                    if (runX == 5) {
                        result += 3;
                    } else if (runX > 5) {
                        result++;
                    }
                } else {
                    runColor = modules[y][x];
                    runX = 1;
                }
            }
        }
        for (int x = 0; x < size; x++) {
            boolean runColor = false;
            int runY = 0;
            for (int y = 0; y < size; y++) {
                if (modules[y][x] == runColor) {
                    runY++;
                    if (runY == 5) {
                        result += 3;
                    } else if (runY > 5) {
                        result++;
                    }
                } else {
                    runColor = modules[y][x];
                    runY = 1;
                }
            }
        }
        for (int y = 0; y < size - 1; y++) {
            for (int x = 0; x < size - 1; x++) {
                boolean color = modules[y][x];
                if (color == modules[y][x + 1] && color == modules[y + 1][x] && color == modules[y + 1][x + 1]) {
                    result += 3;
                }
            }
        }
        int dark = 0;
        for (boolean[] row : modules) {
            for (boolean cell : row) {
                if (cell) {
                    dark++;
                }
            }
        }
        int total = size * size;
        int k = (Math.abs(dark * 20 - total * 10) + total - 1) / total - 1;
        result += Math.max(0, k) * 10;
        return result;
    }

    private static void setFunctionModule(boolean[][] modules, boolean[][] isFunction, int x, int y, boolean dark) {
        modules[y][x] = dark;
        isFunction[y][x] = true;
    }

    private static final class BitBuffer {

        private final byte[] bytes;
        private int length;

        private BitBuffer(int capacityBits) {
            this.bytes = new byte[(capacityBits + 7) / 8];
        }

        private void append(int value, int count) {
            for (int i = count - 1; i >= 0; i--) {
                if (((value >>> i) & 1) != 0) {
                    bytes[length >>> 3] |= (byte) (1 << (7 - (length & 7)));
                }
                length++;
            }
        }

        private byte[] toBytes() {
            return bytes;
        }
    }
}
