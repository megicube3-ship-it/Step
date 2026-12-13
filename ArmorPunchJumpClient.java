package id.armorpunchjump;

import id.armorpunchjump.mixin.MinecraftClientInvoker;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.registry.Registries;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


public class ArmorPunchJumpClient implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("ArmorPunchJump");
    private static KeyBinding comboKey;
    private static KeyBinding maceKey;

    /** Jarak maksimal (blok) dari mata ke hitbox target supaya boleh dipukul. 3.0 = jangkauan serangan survival. */
    private static final double ATTACK_REACH = 3.0;
    /** true selama mace dipegang dari makro J: pukul otomatis tiap ada target yang bisa dipukul. */
    private static boolean autoActive = false;
    /** Jeda antar pukulan auto-hit mace: 20 tick = 1 detik. */
    private static final int AUTO_HIT_COOLDOWN_TICKS = 20;
    private static int autoCooldown = 0;
    private static KeyBinding spearKey;
    private static boolean releaseJumpNextTick = false;

    /** DEBUG sementara: tulis info ke log (level ERROR supaya muncul di latestlog Amethyst). Tidak ada teks di layar. */
    private static final boolean DEBUG = false;

    private static void dbg(String msg) {
        if (DEBUG) LOG.error("[APJ-DEBUG] " + msg);
    }

    private static void dumpHotbar(ClientPlayerEntity p) {
        StringBuilder sb = new StringBuilder("hotbar:");
        for (int i = 0; i < 9; i++) {
            sb.append(" [").append(i).append("]=").append(path(p.getInventory().getStack(i)));
        }
        sb.append(" selected=").append(p.getInventory().getSelectedSlot());
        dbg(sb.toString());
    }

    /** Panggil klik kiri bawaan lewat mixin dan catat hasilnya. */
    private static void debugAttack(MinecraftClient c, String tag) {
        ClientPlayerEntity p = c.player;
        ItemStack held = p.getMainHandStack();
        Vec3d v0 = p.getVelocity();
        String state = "item=" + path(held) + " onGround=" + p.isOnGround() + " gliding=" + p.isGliding()
                + " usingItem=" + p.isUsingItem() + " food=" + p.getHungerManager().getFoodLevel()
                + " cooldownProgress=" + p.getAttackCooldownProgress(0f);
        if ((Object) c instanceof MinecraftClientInvoker invoker) {
            boolean r = invoker.armorpunchjump$doAttack();
            Vec3d v1 = p.getVelocity();
            dbg(tag + " doAttack result=" + r + " " + state + " velBefore=" + v0 + " velAfter=" + v1
                    + " crosshair=" + (c.crosshairTarget == null ? "null" : c.crosshairTarget.getType()));
        } else {
            dbg(tag + " MIXIN TIDAK TERPASANG (invoker null) " + state);
        }
        if (DEBUG) dbg(tag + " held components: " + held.getComponents());
    }

    /** true = tangan pemain (first person) menampilkan item bergonta-ganti cepat setelah makro G jalan. Hanya tampilan. */
    private static final boolean HAND_VISUAL = true;

    @Override
    public void onInitializeClient() {
        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("armorpunchjump", "main"));
        comboKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.armorpunchjump.combo",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_G,
                category
        ));
        maceKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.armorpunchjump.mace",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_J,
                category
        ));
        spearKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.armorpunchjump.spear",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_K,
                category
        ));
        LOG.info("[ArmorPunchJump] v1.10.0 loaded, keys: G = armor-spear-elytra-jump, J = armor-mace auto hit, K = slot kiri-spear-slot kiri");

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (releaseJumpNextTick) {
                client.options.jumpKey.setPressed(false);
                releaseJumpNextTick = false;
            }
            gPendingTick(client);
            autoAttackTick(client);
            while (maceKey.wasPressed()) {
                runMaceCombo(client);
            }
            while (spearKey.wasPressed()) {
                runSpearQuick(client);
            }
            while (comboKey.wasPressed()) {
                LOG.info("[ArmorPunchJump] key pressed");
                requestCombo(client);
            }
        });
    }

    private static String path(ItemStack s) {
        return Registries.ITEM.getId(s.getItem()).getPath();
    }

    /** Armor dada: item apa pun untuk slot dada selain elytra. */
    private static boolean isChestArmor(ItemStack s) {
        if (s.isEmpty() || s.isOf(Items.ELYTRA)) return false;
        EquippableComponent eq = s.get(DataComponentTypes.EQUIPPABLE);
        if (eq != null && eq.slot() == EquipmentSlot.CHEST) return true;
        return path(s).endsWith("_chestplate");
    }

    private static boolean isSpear(ItemStack s) {
        return !s.isEmpty() && path(s).endsWith("_spear");
    }

    private static boolean isElytra(ItemStack s) {
        return !s.isEmpty() && s.isOf(Items.ELYTRA);
    }

    private static int findHotbar(ClientPlayerEntity p, java.util.function.Predicate<ItemStack> test) {
        for (int i = 0; i < 9; i++) {
            if (test.test(p.getInventory().getStack(i))) return i;
        }
        return -1;
    }

    /** Pilih slot hotbar di client DAN langsung kasih tahu server (supaya server tidak ketinggalan). */
    private static void selectSlot(ClientPlayerEntity p, ClientPlayNetworkHandler nh, int slot) {
        p.getInventory().setSelectedSlot(slot);
        if (nh != null) nh.sendPacket(new UpdateSelectedSlotC2SPacket(slot));
    }

    /** Kirim perintah "start gliding" ke server (di server ini berfungsi sebagai toggle kalau sudah gliding). */
    private static void sendStartGliding(ClientPlayerEntity p, ClientPlayNetworkHandler nh) {
        if (nh != null) nh.sendPacket(new ClientCommandC2SPacket(p, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
    }

    // ---------- Makro G: instan kalau bar serangan penuh, kalau belum dipulihkan secepat mungkin ----------

    /** Maksimal menunggu bar serangan pulih (tick) sebelum makro dijalankan paksa. */
    private static final int G_WAIT_MAX_TICKS = 60;
    private static boolean gPending = false;
    private static int gPendingTicks = 0;

    /** Item dengan atribut attack speed lambat (senjata/alat). Item lain (elytra, makanan, blok, tangan kosong) = cepat. */
    private static boolean isSlowItem(ItemStack s) {
        if (s.isEmpty()) return false;
        String n = path(s);
        return n.endsWith("_sword") || n.endsWith("_axe") || n.endsWith("_pickaxe") || n.endsWith("_shovel")
                || n.endsWith("_hoe") || n.endsWith("_spear") || n.equals("mace") || n.equals("trident");
    }

    /** Slot hotbar untuk "parkir" supaya bar serangan terisi paling cepat (slot kosong dulu, lalu item non-senjata). */
    private static int findFastSlot(ClientPlayerEntity p) {
        for (int i = 0; i < 9; i++) {
            if (p.getInventory().getStack(i).isEmpty()) return i;
        }
        return findHotbar(p, s -> !isSlowItem(s));
    }

    /**
     * Spear hanya bisa jab kalau bar serangan penuh. Bar itu di-reset setiap ganti slot dan pulihnya
     * mengikuti attack speed item yang dipegang. Kalau bar sudah penuh: jalan instan seperti biasa.
     * Kalau belum: pindah ke item cepat (bar pulih ~5 tick), lalu makro jalan otomatis begitu bar penuh.
     */
    private static void requestCombo(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        if (p == null || c.interactionManager == null || c.currentScreen != null) return;
        if (gPending) return;
        if (p.getAttackCooldownProgress(0f) >= 1.0f) {
            runCombo(c);
            return;
        }
        gPending = true;
        gPendingTicks = 0;
        if (isSlowItem(p.getMainHandStack())) {
            int fast = findFastSlot(p);
            if (fast != -1) selectSlot(p, c.getNetworkHandler(), fast);
        }
    }

    private static void gPendingTick(MinecraftClient c) {
        if (!gPending) return;
        ClientPlayerEntity p = c.player;
        if (p == null || c.interactionManager == null || c.currentScreen != null) {
            gPending = false;
            return;
        }
        gPendingTicks++;
        if (p.getAttackCooldownProgress(0f) >= 1.0f || gPendingTicks >= G_WAIT_MAX_TICKS) {
            gPending = false;
            runCombo(c);
        }
    }

    private static void runCombo(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        ClientPlayerInteractionManager im = client.interactionManager;
        ClientPlayNetworkHandler nh = client.getNetworkHandler();
        if (player == null || im == null) return;
        if (client.currentScreen != null) {
            LOG.info("[ArmorPunchJump] skipped, screen open");
            return;
        }

        boolean wasGliding = player.isGliding();
        boolean okArmor = false, okSpear = false, okElytra = false;
        String atk = "-";
        java.util.ArrayList<ItemStack> handSeq = new java.util.ArrayList<>();

        // 1) Cari armor di hotbar lalu gunakan (elytra terlepas)
        int slot = findHotbar(player, ArmorPunchJumpClient::isChestArmor);
        if (slot != -1) {
            handSeq.add(player.getInventory().getStack(slot).copy());
            selectSlot(player, nh, slot);
            im.interactItem(player, Hand.MAIN_HAND);
            okArmor = true;
            // Sedang terbang: matikan gliding di server sekarang juga
            // (tanpa ini server baru berhenti gliding di tick berikutnya, jadi lunge tidak jalan)
            if (wasGliding) sendStartGliding(player, nh);
        }

        // 2) Cari spear lalu attack (klik kiri bawaan game, tanpa cek mob)
        slot = findHotbar(player, ArmorPunchJumpClient::isSpear);
        if (slot != -1) {
            handSeq.add(player.getInventory().getStack(slot).copy());
            selectSlot(player, nh, slot);
            dumpHotbar(player);
            debugAttack(client, "G");
            atk = "vanilla";
            okSpear = true;
        }

        // 3) Cari elytra di hotbar lalu gunakan
        slot = findHotbar(player, ArmorPunchJumpClient::isElytra);
        if (slot != -1) {
            handSeq.add(player.getInventory().getStack(slot).copy());
            selectSlot(player, nh, slot);
            im.interactItem(player, Hand.MAIN_HAND);
            okElytra = true;
        }

        // 4) Jump / terbang lagi
        String jump;
        if (wasGliding && okArmor && okElytra) {
            // tadi terbang: nyalakan gliding lagi di server (client memang masih gliding)
            sendStartGliding(player, nh);
            jump = "glide";
        } else if (player.isOnGround()) {
            player.jump();
            jump = "jump";
        } else {
            // di udara tapi belum gliding: tekan tombol jump 1 tick supaya elytra mulai glide
            client.options.jumpKey.setPressed(true);
            releaseJumpNextTick = true;
            jump = "key";
        }

        // Tampilan saja: tangan menampilkan item armor -> spear -> elytra bergantian dengan cepat
        if (HAND_VISUAL && !handSeq.isEmpty()) {
            HandVisual.start(handSeq);
            LOG.error("[APJ-VISUAL] start item=" + handSeq.size() + " hookCalls=" + HandVisual.hookCalls);
        }

        String msg = "Combo: armor=" + yn(okArmor) + " spear=" + yn(okSpear)
                + " atk=" + atk + " elytra=" + yn(okElytra)
                + " fly=" + yn(wasGliding) + " end=" + jump;
        LOG.info("[ArmorPunchJump] " + msg);
    }

    // ---------- Mode mace (J): armor -> mace -> pukul otomatis kalau ada target dalam jangkauan ----------

    /** Target yang bisa dipukul: makhluk hidup di crosshair DAN hitbox-nya cukup dekat. */
    private static Entity validTarget(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        HitResult hit = c.crosshairTarget;
        if (p == null || !(hit instanceof EntityHitResult entityHit)) return null;
        Entity e = entityHit.getEntity();
        if (!(e instanceof LivingEntity living)) return null;
        if (e instanceof ArmorStandEntity) return null;
        if (!living.isAlive() || !living.isAttackable() || living.isInvulnerable()) return null;
        // wajib cukup dekat: jarak dari mata ke titik kena di hitbox
        if (entityHit.getPos().distanceTo(p.getEyePos()) > ATTACK_REACH) return null;
        return e;
    }

    private static void runMaceCombo(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        ClientPlayerInteractionManager im = client.interactionManager;
        ClientPlayNetworkHandler nh = client.getNetworkHandler();
        if (player == null || im == null || client.currentScreen != null) return;

        boolean wasGliding = player.isGliding();

        // 1) Cari armor di hotbar lalu gunakan
        int slot = findHotbar(player, ArmorPunchJumpClient::isChestArmor);
        if (slot != -1) {
            selectSlot(player, nh, slot);
            im.interactItem(player, Hand.MAIN_HAND);
            // sedang terbang: matikan gliding di server sekarang juga (sama seperti mode G)
            if (wasGliding) sendStartGliding(player, nh);
        }

        // 2) Cari mace lalu pegang; setelah itu pukul otomatis kalau ada target dalam jangkauan
        slot = findHotbar(player, s -> !s.isEmpty() && s.isOf(Items.MACE));
        if (slot != -1) {
            selectSlot(player, nh, slot);
            autoActive = true;
            autoCooldown = 0; // pukulan pertama langsung, setelah itu jeda 1 detik
            autoAttackTick(client);
        } else {
            autoActive = false;
            LOG.info("[ArmorPunchJump] mace tidak ada di hotbar");
        }
    }

    /** Dipanggil tiap tick selama auto-hit aktif. Berhenti kalau mace tidak dipegang lagi. */
    private static void autoAttackTick(MinecraftClient c) {
        if (!autoActive) return;
        ClientPlayerEntity p = c.player;
        if (p == null || c.interactionManager == null || c.currentScreen != null
                || !p.isAlive() || !p.getMainHandStack().isOf(Items.MACE)) {
            autoActive = false;
            return;
        }

        if (autoCooldown > 0) {
            autoCooldown--;
            if (autoCooldown > 0) return; // masih jeda, jangan spam
        }

        Entity target = validTarget(c);
        if (target == null) return;

        boolean hit;
        if ((Object) c instanceof MinecraftClientInvoker invoker) {
            hit = invoker.armorpunchjump$doAttack();
        } else {
            c.interactionManager.attackEntity(p, target);
            p.swingHand(Hand.MAIN_HAND);
            hit = true;
        }
        // dihitung setiap serangan dicoba: hasil doAttack() tidak bisa dipercaya untuk serangan ke entity
        autoCooldown = AUTO_HIT_COOLDOWN_TICKS;
    }

    // ---------- Mode K: slot paling kiri -> spear punch -> slot paling kiri (semua dalam satu tick) ----------

    private static void runSpearQuick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        ClientPlayNetworkHandler nh = client.getNetworkHandler();
        if (player == null || client.interactionManager == null || client.currentScreen != null) return;

        // 1) pindah ke slot paling kiri
        selectSlot(player, nh, 0);

        // 2) cari spear di hotbar, pindah, punch
        int spear = findHotbar(player, ArmorPunchJumpClient::isSpear);
        if (spear != -1) {
            selectSlot(player, nh, spear);
            if ((Object) client instanceof MinecraftClientInvoker invoker) {
                invoker.armorpunchjump$doAttack();
            } else {
                HitResult hit = client.crosshairTarget;
                if (hit instanceof EntityHitResult entityHit) {
                    client.interactionManager.attackEntity(player, entityHit.getEntity());
                }
                player.swingHand(Hand.MAIN_HAND);
            }
        }

        // 3) balik ke slot paling kiri
        selectSlot(player, nh, 0);
    }

    private static String yn(boolean b) {
        return b ? "Y" : "N";
    }
}
