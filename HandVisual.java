package id.armorpunchjump;

import net.minecraft.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Tampilan saja (client-side): urutan item yang ditampilkan di tangan first person setelah makro G.
 * Tidak mengubah inventory, slot, atau paket ke server.
 */
public final class HandVisual {
    private static final Logger LOG = LoggerFactory.getLogger("ArmorPunchJump");

    /** Berapa tick tiap item ditampilkan di tangan (3 tick = 0,15 detik). */
    public static final int TICKS_PER_ITEM = 3;

    private static ItemStack[] seq = new ItemStack[0];
    private static int index = 0;
    private static int ticks = 0;
    private static int shownTicks = 0;

    /** Berapa kali hook renderer tangan dipanggil sejak game start (0 = mixin tidak terpasang). Untuk diagnosis. */
    public static int hookCalls = 0;

    private HandVisual() {}

    public static void start(List<ItemStack> items) {
        seq = items.toArray(new ItemStack[0]);
        index = 0;
        ticks = 0;
        shownTicks = 0;
    }

    /** Dipanggil sekali per tick oleh renderer tangan. Mengembalikan item yang harus tampil, atau null kalau tidak aktif. */
    public static ItemStack next() {
        hookCalls++;
        if (index >= seq.length) return null;
        ItemStack s = seq[index];
        shownTicks++;
        if (shownTicks == 1) {
            LOG.error("[APJ-VISUAL] hook renderer jalan, urutan dimulai (item=" + seq.length + ")");
        }
        if (++ticks >= TICKS_PER_ITEM) {
            ticks = 0;
            index++;
            if (index >= seq.length) {
                LOG.error("[APJ-VISUAL] urutan selesai, tick tampil=" + shownTicks);
            }
        }
        return s;
    }
}
