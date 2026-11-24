package com.tripsync.export;

import java.util.ArrayList;
import java.util.List;

/**
 * OpenPDF 로 OTF(CFF) 글꼴을 PDF 에 넣을 때 일부 글자가 빈칸으로 나오는 문제를 막는다.
 *
 * <p>OpenPDF 는 PDF 본문에 글자를 '글리프 번호(GID)' 로 적는데, PDF 뷰어는 CID 방식 CFF 글꼴에서 그 번호를
 * 'CID' 로 읽는다. Pretendard 는 CID 방식이고 괄호 · 물결표 · 따옴표 같은 글자는 GID 와 CID 가 달라서
 * 엉뚱한(subset 에서 비워진) 글리프를 찾아 빈칸이 됐다.
 *
 * <p>그래서 PDF 에 넣을 사본의 CFF charset(GID → CID 표)을 'CID = GID' 인 구간 하나(5바이트)로 바꾼다.
 * 원래 표보다 짧으니 같은 자리에 덮어쓰고, 다른 데이터의 위치는 하나도 바뀌지 않는다.
 * 화면에 쓰는 글꼴 파일은 그대로 두고, 모양(글리프)도 바뀌지 않는다.
 */
final class CffCharset {

    private static final int OP_CHARSET = 15;
    private static final int OP_CHARSTRINGS = 17;
    private static final int OP_ROS = 1200 + 30;
    private static final int OP_CID_COUNT = 1200 + 34;
    private static final int DEFAULT_CID_COUNT = 8720;

    private CffCharset() {
    }

    /**
     * CID = GID 로 바꾼 사본을 돌려준다. OTF 안의 CFF 가 CID 방식이 아니거나(이 경우 OpenPDF 가 알아서
     * CID = GID 로 만든다) 예상한 모양이 아니면 원본 배열을 그대로 돌려준다.
     */
    static byte[] withIdentityCids(byte[] otf) {
        try {
            int cff = cffTableOffset(otf);
            if (cff < 0) {
                return otf;
            }
            TopDict top = TopDict.read(otf, cff);
            if (top == null || !top.cidKeyed || top.charset <= 2 || top.charStrings <= 0) {
                return otf;
            }
            int glyphs = u16(otf, cff + top.charStrings);
            if (glyphs < 2 || glyphs - 2 > 0xFFFF || top.cidCount < glyphs) {
                return otf;
            }
            int at = cff + top.charset;
            if (charsetSize(otf, at, glyphs) < 5) {
                return otf;
            }
            byte[] out = otf.clone();
            out[at] = 2;                              // format 2: (첫 CID, 이어지는 개수) 구간
            out[at + 1] = 0;
            out[at + 2] = 1;                          // 1번 글리프의 CID = 1 (0번 .notdef 는 표에 없다)
            out[at + 3] = (byte) ((glyphs - 2) >> 8);
            out[at + 4] = (byte) (glyphs - 2);        // 나머지 glyphs-2 개가 1씩 늘어난다
            return out;
        } catch (IndexOutOfBoundsException malformed) {
            return otf;
        }
    }

    /** OTF 파일에서 'CFF ' 표가 시작하는 위치. OTF(CFF) 가 아니면 -1. */
    static int cffTableOffset(byte[] otf) {
        if (otf.length < 12 || u32(otf, 0) != 0x4F54544FL) {   // 'OTTO'
            return -1;
        }
        int tables = u16(otf, 4);
        for (int i = 0; i < tables; i++) {
            int record = 12 + 16 * i;
            if (u32(otf, record) == 0x43464620L) {              // 'CFF '
                long offset = u32(otf, record + 8);
                return offset < otf.length ? (int) offset : -1;
            }
        }
        return -1;
    }

    /** cffStart 에서 시작하는 CFF 의 모든 글리프가 CID = GID 인지. CID 방식이 아니면 false. */
    static boolean isIdentity(byte[] data, int cffStart) {
        TopDict top = TopDict.read(data, cffStart);
        if (top == null || !top.cidKeyed || top.charset <= 2) {
            return false;
        }
        int glyphs = u16(data, cffStart + top.charStrings);
        int[] cids = cids(data, cffStart + top.charset, glyphs);
        for (int gid = 0; gid < glyphs; gid++) {
            if (cids[gid] != gid) {
                return false;
            }
        }
        return true;
    }

    /** charset 을 읽어 글리프 번호 → CID 배열로. */
    private static int[] cids(byte[] d, int at, int glyphs) {
        int[] cids = new int[glyphs];
        int format = u8(d, at);
        int p = at + 1;
        int gid = 1;
        while (gid < glyphs) {
            if (format == 0) {
                cids[gid++] = u16(d, p);
                p += 2;
            } else if (format == 1 || format == 2) {
                int first = u16(d, p);
                int left = format == 1 ? u8(d, p + 2) : u16(d, p + 2);
                p += format == 1 ? 3 : 4;
                for (int k = 0; k <= left && gid < glyphs; k++) {
                    cids[gid++] = first + k;
                }
            } else {
                throw new IllegalArgumentException("알 수 없는 CFF charset 형식: " + format);
            }
        }
        return cids;
    }

    /** charset 표가 차지하는 바이트 수. 모르는 형식이면 -1. */
    private static int charsetSize(byte[] d, int at, int glyphs) {
        int need = glyphs - 1;
        int format = u8(d, at);
        if (format == 0) {
            return 1 + 2 * need;
        }
        if (format != 1 && format != 2) {
            return -1;
        }
        int p = at + 1;
        int covered = 0;
        while (covered < need) {
            int left = format == 1 ? u8(d, p + 2) : u16(d, p + 2);
            p += format == 1 ? 3 : 4;
            covered += left + 1;
        }
        return p - at;
    }

    /** Top DICT 에서 필요한 값만 (offset 은 CFF 시작 기준). */
    private static final class TopDict {
        boolean cidKeyed;
        int charset;
        int charStrings = -1;
        int cidCount = DEFAULT_CID_COUNT;

        static TopDict read(byte[] d, int cff) {
            if (u8(d, cff) != 1) {
                return null;                                   // CFF 1 만
            }
            int p = cff + u8(d, cff + 2);                      // header 크기
            p = skipIndex(d, p);                               // Name INDEX
            int count = u16(d, p);
            if (count < 1) {
                return null;
            }
            int offSize = u8(d, p + 2);
            int offsets = p + 3;
            int dataBase = offsets + (count + 1) * offSize - 1;
            int start = dataBase + offset(d, offsets, offSize);
            int end = dataBase + offset(d, offsets + offSize, offSize);

            TopDict top = new TopDict();
            List<Integer> operands = new ArrayList<>();
            int q = start;
            while (q < end) {
                int b0 = u8(d, q);
                if (b0 <= 21) {
                    int op = b0;
                    q++;
                    if (b0 == 12) {
                        op = 1200 + u8(d, q++);
                    }
                    int last = operands.isEmpty() ? 0 : operands.get(operands.size() - 1);
                    switch (op) {
                        case OP_CHARSET -> top.charset = last;
                        case OP_CHARSTRINGS -> top.charStrings = last;
                        case OP_ROS -> top.cidKeyed = true;
                        case OP_CID_COUNT -> top.cidCount = last;
                        default -> { }
                    }
                    operands.clear();
                } else if (b0 == 28) {
                    operands.add((int) (short) u16(d, q + 1));
                    q += 3;
                } else if (b0 == 29) {
                    operands.add((int) u32(d, q + 1));
                    q += 5;
                } else if (b0 == 30) {                         // 실수: 0xF 반바이트에서 끝
                    q++;
                    int b;
                    do {
                        b = u8(d, q++);
                    } while ((b >> 4) != 0xF && (b & 0xF) != 0xF);
                    operands.add(0);
                } else if (b0 >= 32 && b0 <= 246) {
                    operands.add(b0 - 139);
                    q++;
                } else if (b0 >= 247 && b0 <= 250) {
                    operands.add((b0 - 247) * 256 + u8(d, q + 1) + 108);
                    q += 2;
                } else if (b0 >= 251 && b0 <= 254) {
                    operands.add(-(b0 - 251) * 256 - u8(d, q + 1) - 108);
                    q += 2;
                } else {
                    return null;                               // 예약된 바이트
                }
            }
            return top;
        }
    }

    private static int skipIndex(byte[] d, int p) {
        int count = u16(d, p);
        if (count == 0) {
            return p + 2;
        }
        int offSize = u8(d, p + 2);
        int last = offset(d, p + 3 + count * offSize, offSize);
        return p + 3 + (count + 1) * offSize + last - 1;
    }

    private static int offset(byte[] d, int p, int size) {
        int v = 0;
        for (int i = 0; i < size; i++) {
            v = (v << 8) | u8(d, p + i);
        }
        return v;
    }

    private static int u8(byte[] d, int p) {
        return d[p] & 0xFF;
    }

    private static int u16(byte[] d, int p) {
        return (u8(d, p) << 8) | u8(d, p + 1);
    }

    private static long u32(byte[] d, int p) {
        return ((long) u16(d, p) << 16) | u16(d, p + 2);
    }
}
