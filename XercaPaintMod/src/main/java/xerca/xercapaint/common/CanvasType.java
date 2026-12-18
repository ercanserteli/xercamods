package xerca.xercapaint.common;


public enum CanvasType {
    SMALL(0, 1, 1), SIZE_2X2(1, 2, 2), SIZE_2X1(2, 2, 1), SIZE_1X2(3, 1, 2),
    SIZE_3X2(4, 3, 2), SIZE_2X3(5, 2, 3), SIZE_3X3(6, 3, 3), SIZE_4X2(7, 4, 2),
    SIZE_2X4(8, 2, 4), SIZE_4X3(9, 4, 3), SIZE_3X4(10, 3, 4), SIZE_4X4(11, 4, 4);

    private static final int PIXELS_PER_BLOCK = 16;
    private static final CanvasType[] BY_CODE = new CanvasType[values().length];
    /**
     * Pixel count of the largest canvas
     */
    public static final int MAX_AREA;

    static {
        int maxArea = 0;
        for (CanvasType type : values()) {
            BY_CODE[type.code] = type;
            maxArea = Math.max(maxArea, getWidth(type) * getHeight(type));
        }
        MAX_AREA = maxArea;
    }

    // Persisted in saves, export files and packets, so codes must never change
    private final byte code;
    private final int blockWidth;
    private final int blockHeight;

    CanvasType(int code, int blockWidth, int blockHeight) {
        this.code = (byte) code;
        this.blockWidth = blockWidth;
        this.blockHeight = blockHeight;
    }

    public byte toByte() {
        return code;
    }

    public static CanvasType fromByte(byte x) {
        return x > 0 && x < BY_CODE.length ? BY_CODE[x] : SMALL;
    }

    public static int getWidth(CanvasType canvasType) {
        return canvasType.blockWidth * PIXELS_PER_BLOCK;
    }

    public static int getHeight(CanvasType canvasType) {
        return canvasType.blockHeight * PIXELS_PER_BLOCK;
    }

    public boolean isSquare() {
        return blockWidth == blockHeight;
    }
}
