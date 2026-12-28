package dev.aeolian.mixin;

import dev.aeolian.core.AeolianServer;
import java.util.function.LongFunction;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Land stays unseen until its snow and leaves are up to date. The game sends whatever is left out here later. */
@Mixin(PlayerChunkSender.class)
abstract class PlayerChunkSenderMixin {
    @ModifyArg(method = "collectChunksToSend", at = @At(value = "INVOKE", target = "Ljava/util/stream/LongStream;mapToObj(Ljava/util/function/LongFunction;)Ljava/util/stream/Stream;"))
    private LongFunction<LevelChunk> aeolian$holdBack(LongFunction<LevelChunk> find) {
        return pos -> {
            LevelChunk chunk = find.apply(pos);
            return chunk == null || AeolianServer.isHeldBack(chunk) ? null : chunk;
        };
    }
}
