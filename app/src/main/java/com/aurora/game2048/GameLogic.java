package com.aurora.game2048;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 2048 的纯逻辑实现，与 Android 无关，便于单元测试与动画驱动。
 */
public final class GameLogic {

    public static final int SIZE = 4;
    public static final int CELLS = SIZE * SIZE;
    public static final int WIN_VALUE = 2048;

    /** 0=上 1=右 2=下 3=左 */
    public static final int UP = 0, RIGHT = 1, DOWN = 2, LEFT = 3;

    private final int[] cells = new int[CELLS];
    private final Random random;
    private int score;

    public GameLogic() {
        this(new Random());
    }

    public GameLogic(Random random) {
        this.random = random;
    }

    public void reset() {
        for (int i = 0; i < CELLS; i++) cells[i] = 0;
        score = 0;
        spawnRandom();
        spawnRandom();
    }

    public int get(int row, int col) {
        return cells[row * SIZE + col];
    }

    public int[] copyCells() {
        int[] out = new int[CELLS];
        System.arraycopy(cells, 0, out, 0, CELLS);
        return out;
    }

    public void restore(int[] state, int score) {
        System.arraycopy(state, 0, cells, 0, CELLS);
        this.score = score;
    }

    public int getScore() {
        return score;
    }

    public int maxValue() {
        int max = 0;
        for (int v : cells) if (v > max) max = v;
        return max;
    }

    public boolean hasMoves() {
        for (int i = 0; i < CELLS; i++) if (cells[i] == 0) return true;
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                int v = cells[r * SIZE + c];
                if (c + 1 < SIZE && cells[r * SIZE + c + 1] == v) return true;
                if (r + 1 < SIZE && cells[(r + 1) * SIZE + c] == v) return true;
            }
        }
        return false;
    }

    public static final class Slide {
        public final int fromRow, fromCol, toRow, toCol, value;
        /** true 表示这一张牌会并入目标格（目标格会做合并弹跳） */
        public final boolean mergeInto;

        Slide(int fromRow, int fromCol, int toRow, int toCol, int value, boolean mergeInto) {
            this.fromRow = fromRow;
            this.fromCol = fromCol;
            this.toRow = toRow;
            this.toCol = toCol;
            this.value = value;
            this.mergeInto = mergeInto;
        }
    }

    public static final class Spawn {
        public final int row, col, value;

        Spawn(int row, int col, int value) {
            this.row = row;
            this.col = col;
            this.value = value;
        }
    }

    public static final class MoveResult {
        public boolean moved;
        public int gained;
        /** 合并后的目标格（下标 row*4+col） */
        public final boolean[] mergedCells = new boolean[CELLS];
        public final List<Slide> slides = new ArrayList<>(8);
        public final List<Spawn> spawns = new ArrayList<>(1);
    }

    /**
     * 执行一次移动。仅在确实发生位移/合并时改变棋盘，并生成一张新牌。
     */
    public MoveResult move(int direction) {
        MoveResult result = new MoveResult();
        int[] next = new int[CELLS];
        boolean[] merged = new boolean[CELLS];
        int gained = 0;

        for (int line = 0; line < SIZE; line++) {
            int[] rowOf = new int[SIZE];
            int[] colOf = new int[SIZE];
            for (int i = 0; i < SIZE; i++) {
                switch (direction) {
                    case UP:
                        rowOf[i] = i;
                        colOf[i] = line;
                        break;
                    case DOWN:
                        rowOf[i] = SIZE - 1 - i;
                        colOf[i] = line;
                        break;
                    case LEFT:
                        rowOf[i] = line;
                        colOf[i] = i;
                        break;
                    default: // RIGHT
                        rowOf[i] = line;
                        colOf[i] = SIZE - 1 - i;
                        break;
                }
            }

            int[] values = new int[SIZE];
            int[] sourceIndex = new int[SIZE];
            int count = 0;
            for (int i = 0; i < SIZE; i++) {
                int v = cells[rowOf[i] * SIZE + colOf[i]];
                if (v != 0) {
                    values[count] = v;
                    sourceIndex[count] = i;
                    count++;
                }
            }

            int[] lineOut = new int[SIZE];
            int outIndex = 0;
            int p = 0;
            while (p < count) {
                int v = values[p];
                if (p + 1 < count && values[p + 1] == v) {
                    int mergedValue = v * 2;
                    lineOut[outIndex] = mergedValue;
                    gained += mergedValue;
                    int tr = rowOf[outIndex], tc = colOf[outIndex];
                    merged[tr * SIZE + tc] = true;
                    int ar = rowOf[sourceIndex[p]], ac = colOf[sourceIndex[p]];
                    int br = rowOf[sourceIndex[p + 1]], bc = colOf[sourceIndex[p + 1]];
                    result.slides.add(new Slide(ar, ac, tr, tc, v, true));
                    result.slides.add(new Slide(br, bc, tr, tc, v, true));
                    p += 2;
                } else {
                    lineOut[outIndex] = v;
                    int tr = rowOf[outIndex], tc = colOf[outIndex];
                    int ar = rowOf[sourceIndex[p]], ac = colOf[sourceIndex[p]];
                    result.slides.add(new Slide(ar, ac, tr, tc, v, false));
                    p += 1;
                }
                outIndex++;
            }

            for (int i = 0; i < SIZE; i++) {
                int idx = rowOf[i] * SIZE + colOf[i];
                next[idx] = lineOut[i];
            }
        }

        for (int i = 0; i < CELLS; i++) {
            if (next[i] != cells[i]) {
                result.moved = true;
                break;
            }
        }
        if (!result.moved) {
            result.slides.clear();
            return result;
        }

        System.arraycopy(next, 0, cells, 0, CELLS);
        score += gained;
        result.gained = gained;
        System.arraycopy(merged, 0, result.mergedCells, 0, CELLS);

        // 生成新牌
        int empty = 0;
        for (int v : cells) if (v == 0) empty++;
        if (empty > 0) {
            int pick = random.nextInt(empty);
            for (int i = 0; i < CELLS; i++) {
                if (cells[i] == 0) {
                    if (pick == 0) {
                        int value = random.nextInt(10) == 0 ? 4 : 2;
                        cells[i] = value;
                        result.spawns.add(new Spawn(i / SIZE, i % SIZE, value));
                        break;
                    }
                    pick--;
                }
            }
        }
        return result;
    }

    private void spawnRandom() {
        int empty = 0;
        for (int v : cells) if (v == 0) empty++;
        if (empty == 0) return;
        int pick = random.nextInt(empty);
        for (int i = 0; i < CELLS; i++) {
            if (cells[i] == 0) {
                if (pick == 0) {
                    cells[i] = random.nextInt(10) == 0 ? 4 : 2;
                    return;
                }
                pick--;
            }
        }
    }
}
