package dev.nottambok.gtnhaibot.client;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.client.Minecraft;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.S32PacketConfirmTransaction;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;

/**
 * Tracks the server's answers to the bot's container clicks. The client applies a click immediately as a prediction;
 * the server answers every click with a confirm-transaction packet (accepted, or rejected followed by a full container
 * resync). Waiting for those answers replaces guessing a number of ticks, which fails on a lagging server.
 */
public final class ContainerSync {

    private static final String HANDLER_NAME = "gtnh_ai_bot:container_sync";
    private static Field bogoSorterFlag = findBogoSorterFlag();

    private final AtomicInteger answers = new AtomicInteger();
    private final AtomicInteger rejections = new AtomicInteger();
    private volatile int sent;
    private boolean answeredLastCheck;

    /** Sends a container click and counts it as awaiting a server answer. */
    public void click(Minecraft mc, int windowId, int slot, int button, int mode) {
        allowClientPickup();
        mc.playerController.windowClick(windowId, slot, button, mode, mc.thePlayer);
        // Answers to clicks the player made by hand must not count toward the bot's click.
        sent = Math.max(sent, answers.get()) + 1;
        answeredLastCheck = false;
    }

    /**
     * True once the server has answered every click and those answers have been applied on the client thread. Packets
     * are counted when they arrive on the network thread, so an answer is trusted only on the check after it was seen.
     */
    public boolean isSettled() {
        boolean answered = answers.get() >= sent;
        boolean settled = answered && answeredLastCheck;
        answeredLastCheck = answered;
        return settled;
    }

    /**
     * BogoSorter makes {@code Slot.canTakeStack} return false on the client until its flag is set, which it only does
     * when a person first clicks inside a container screen. Until then the client does not predict pickups while the
     * server applies them, so the client inventory goes stale and the next click is rejected. Bot clicks need the
     * same state as a person's.
     */
    private static void allowClientPickup() {
        if (bogoSorterFlag == null) return;
        try {
            bogoSorterFlag.setBoolean(null, true);
        } catch (Exception ignored) {
            bogoSorterFlag = null;
        }
    }

    private static Field findBogoSorterFlag() {
        try {
            Field field = Class.forName("com.cleanroommc.bogosorter.ShortcutHandler")
                .getField("SetCanTakeStack");
            return field.getType() == boolean.class ? field : null;
        } catch (Throwable absent) {
            return null;
        }
    }

    public int getRejections() {
        return rejections.get();
    }

    @SubscribeEvent
    public void onConnect(FMLNetworkEvent.ClientConnectedToServerEvent event) {
        answers.set(0);
        rejections.set(0);
        sent = 0;
        answeredLastCheck = false;
        install(event.manager);
    }

    private void install(NetworkManager manager) {
        if (manager.channel()
            .pipeline()
            .get(HANDLER_NAME) != null) return;
        manager.channel()
            .pipeline()
            .addBefore("packet_handler", HANDLER_NAME, new ChannelInboundHandlerAdapter() {

                @Override
                public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
                    if (msg instanceof S32PacketConfirmTransaction) {
                        if (!((S32PacketConfirmTransaction) msg).func_148888_e()) rejections.incrementAndGet();
                        answers.incrementAndGet();
                    }
                    super.channelRead(ctx, msg);
                }
            });
    }
}
