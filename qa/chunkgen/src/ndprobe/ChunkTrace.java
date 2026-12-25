package ndprobe;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

/**
 * QA only. With ndprobe.trace=x,y,z it writes the lower blocks of the chunks around that block after every generation
 * step near it, every write to the block itself, and what the Nether floor's boundary data says about its column.
 */
public final class ChunkTrace {
    public static final int[] AT = parse();
    private static DataOutputStream out;
    private static int chunkX;
    private static int chunkZ;

    private ChunkTrace() {
    }

    private static int[] parse() {
        String at = System.getProperty("ndprobe.trace");
        if (at == null) {
            return null;
        }
        String[] n = at.split(",");
        int[] parsed = {Integer.parseInt(n[0]), Integer.parseInt(n[1]), Integer.parseInt(n[2])};
        chunkX = parsed[0] >> 4;
        chunkZ = parsed[2] >> 4;
        return parsed;
    }

    /** The chunk's blocks from its floor up to Y 63, if it is the target or beside it. */
    public static synchronized void step(String name, ChunkPos cause, ChunkAccess chunk) {
        if (AT == null || Math.abs(chunk.getPos().x - chunkX) > 1 || Math.abs(chunk.getPos().z - chunkZ) > 1) {
            return;
        }
        try {
            DataOutputStream to = out();
            to.writeUTF("S");
            to.writeUTF(name + " by " + cause.x + "," + cause.z);
            to.writeInt(chunk.getPos().x);
            to.writeInt(chunk.getPos().z);
            for (int y = -64; y < 64; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        to.writeInt(Block.getId(chunk.getSection(chunk.getSectionIndex(y)).getBlockState(x, y & 15, z)));
                    }
                }
            }
            to.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static synchronized void line(String line) {
        try {
            out().writeUTF("L");
            out().writeUTF(line);
            out().flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static boolean at(int x, int y, int z) {
        return AT != null && AT[0] == x && AT[1] == y && AT[2] == z;
    }

    public static void write(int x, int y, int z, BlockState state) {
        if (!at(x, y, z)) {
            return;
        }
        StringBuilder text = new StringBuilder("write " + state);
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            String type = frame.getClassName();
            if (!type.startsWith("java.") && !type.startsWith("jdk.") && !type.startsWith("ndprobe") && text.length() < 1500) {
                text.append(" < ").append(type.substring(type.lastIndexOf('.') + 1)).append('.').append(frame.getMethodName())
                        .append(':').append(frame.getLineNumber());
            }
        }
        line(text.toString());
    }

    private static DataOutputStream out() throws IOException {
        if (out == null) {
            out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(Path.of(System.getProperty("ndprobe.traceOut"))), 1 << 16, true));
        }
        return out;
    }

    public static synchronized void close() {
        try {
            if (out != null) {
                out.writeUTF("E");
                out.close();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
