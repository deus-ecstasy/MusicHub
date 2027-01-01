package android.util;

import java.util.TreeMap;

/** Stand-in for Android's class, which is only a stub on the PC: Media3's Player.Commands needs it in unit tests. */
public class SparseBooleanArray {
    private final TreeMap<Integer, Boolean> map = new TreeMap<>();

    public void append(int key, boolean value) { map.put(key, value); }
    public void put(int key, boolean value) { map.put(key, value); }
    public void delete(int key) { map.remove(key); }
    public boolean get(int key) { return get(key, false); }
    public boolean get(int key, boolean fallback) { return map.getOrDefault(key, fallback); }
    public int size() { return map.size(); }
    public int keyAt(int index) { return map.keySet().stream().skip(index).findFirst().orElseThrow(IndexOutOfBoundsException::new); }
    @Override public boolean equals(Object o) { return o instanceof SparseBooleanArray && ((SparseBooleanArray) o).map.equals(map); }
    @Override public int hashCode() { return map.hashCode(); }
}
