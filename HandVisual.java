package id.armorpunchjump;

import net.minecraft.item.ItemStack;

import java.util.List;

/**
 * Tampilan saja (client-side): urutan item yang ditampilkan di tangan first person setelah makro G.
 * Tidak mengubah inventory, slot, atau paket ke server.
 */
public final class HandVisual {
    /** Berapa tick tiap item ditampilkan di tangan (2 tick = 0,1 detik). */
    public static final int TICKS_PER_ITEM = 2;

    private static ItemStack[] seq = new ItemStack[0];
    private static int index = 0;
    private static int ticks = 0;

    private HandVisual() {}

    public static void start(List<ItemStack> items) {
        seq = items.toArray(new ItemStack[0]);
        index = 0;
        ticks = 0;
    }

    /** Dipanggil sekali per tick oleh renderer tangan. Mengembalikan item yang harus tampil, atau null kalau tidak aktif. */
    public static ItemStack next() {
        if (index >= seq.length) return null;
        ItemStack s = seq[index];
        if (++ticks >= TICKS_PER_ITEM) {
            ticks = 0;
            index++;
        }
        return s;
    }
}
