package xerca.xercapaint.common.entity;

import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.entity.IEntityAdditionalSpawnData;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.PlayMessages;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import xerca.xercapaint.common.CanvasType;
import xerca.xercapaint.common.XercaPaint;
import xerca.xercapaint.common.item.ItemCanvas;
import xerca.xercapaint.common.item.ItemPalette;
import xerca.xercapaint.common.network.NetworkSender;
import xerca.xercapaint.common.packets.OpenGuiPacket;
import xerca.xercapaint.common.packets.PictureRequestPacket;
import xerca.xercapaint.common.packets.PictureSendPacket;

import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class EntityCanvas extends HangingEntity implements IEntityAdditionalSpawnData, CanvasHolder {
    private static final int[] NO_PIXELS = new int[0];
    /**
     * One canvas pixel in blocks
     */
    private static final double EDGE_LEEWAY = 1.0D / 16.0D;

    private String canvasName = "";
    private final PaintLock paintLock = new PaintLock();
    private int tickCounter1;
    private CanvasType canvasType = CanvasType.SMALL;
    private boolean glass;
    private static final EntityDataAccessor<Integer> ROTATION = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CANVAS_VERSION = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> CANVAS_ROTATION_LOCKED = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> CANVAS_SIGNED = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> CANVAS_TITLE = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> CANVAS_AUTHOR = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> CANVAS_GENERATION = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.INT);
    // Concurrent since the integrated server and the client thread share it in singleplayer
    public static final Map<String, Picture> PICTURES = Maps.newConcurrentMap();
    private static final Set<String> PICTURE_REQUESTS = Sets.newHashSet();

    public EntityCanvas(Level world, CompoundTag canvasNBT, BlockPos pos, Direction facing, CanvasType canvasType, boolean glass, int rotation) {
        super(Entities.CANVAS.get(), world, pos);
        this.canvasName = canvasNBT.getString(ItemCanvas.TAG_CANVAS_ID);
        int version = canvasNBT.getInt(ItemCanvas.TAG_VERSION);
        this.setCanvasVersion(version);
        this.readSignature(canvasNBT);
        this.canvasType = canvasType;
        this.glass = glass;
        this.setRotation(rotation);

        this.setDirection(facing);

        Picture picture = PICTURES.get(canvasName);
        if (picture == null || picture.version < version) {
            PICTURES.put(canvasName, pictureOf(canvasNBT, version));
        }
    }

    private void readSignature(CompoundTag canvasNBT) {
        if (canvasNBT.contains(ItemCanvas.TAG_TITLE) && canvasNBT.contains(ItemCanvas.TAG_AUTHOR)) {
            setSignature(true, canvasNBT.getString(ItemCanvas.TAG_TITLE), canvasNBT.getString(ItemCanvas.TAG_AUTHOR), canvasNBT.getInt(ItemCanvas.TAG_GENERATION));
        } else {
            setSignature(false, "", "", 0);
        }
    }

    private void setSignature(boolean signed, String title, String author, int generation) {
        this.getEntityData().set(CANVAS_SIGNED, signed);
        this.getEntityData().set(CANVAS_TITLE, title);
        this.getEntityData().set(CANVAS_AUTHOR, author);
        this.getEntityData().set(CANVAS_GENERATION, generation);
    }

    public boolean isSigned() {
        return this.getEntityData().get(CANVAS_SIGNED);
    }

    private static Picture pictureOf(CompoundTag canvasNBT, int version) {
        return new Picture(version, canvasNBT.getIntArray(ItemCanvas.TAG_PIXELS),
                canvasNBT.getBoolean(ItemCanvas.TAG_SIDES_ACTIVE), canvasNBT.getIntArray(ItemCanvas.TAG_SIDE_PIXELS));
    }

    public EntityCanvas(EntityType<? extends HangingEntity> entityCanvasEntityType, Level world) {
        super(entityCanvasEntityType, world);
    }

    public EntityCanvas(PlayMessages.SpawnEntity ignoredSpawnEntity, Level world) {
        super(Entities.CANVAS.get(), world);
    }

    @Override
    protected void defineSynchedData() {
        this.getEntityData().define(ROTATION, 0);
        this.getEntityData().define(CANVAS_VERSION, 0);
        this.getEntityData().define(CANVAS_ROTATION_LOCKED, false);
        this.getEntityData().define(CANVAS_SIGNED, false);
        this.getEntityData().define(CANVAS_TITLE, "");
        this.getEntityData().define(CANVAS_AUTHOR, "");
        this.getEntityData().define(CANVAS_GENERATION, 0);
    }

    @Override
    public void onSyncedDataUpdated(@NotNull EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (CANVAS_VERSION.equals(key) && this.level().isClientSide) {
            requestPictureIfStale();
        }
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof EntityCanvas other)) {
            return false;
        }
        return Objects.equals(this.getUUID(), other.getUUID());
    }

    @Override
    public int hashCode() {
        return Objects.hash(EntityCanvas.class, this.getUUID());
    }

    public static boolean isPictureRequested(String canvasId) {
        return PICTURE_REQUESTS.contains(canvasId);
    }

    public static void markPictureRequested(String canvasId) {
        PICTURE_REQUESTS.add(canvasId);
    }

    public static void clearPictureRequest(String canvasId) {
        PICTURE_REQUESTS.remove(canvasId);
    }

    public CanvasType getCanvasType() {
        return canvasType;
    }

    public boolean isGlass() {
        return glass;
    }

    @Override
    public int getWidth() {
        return CanvasType.getWidth(canvasType);
    }

    @Override
    public int getHeight() {
        return CanvasType.getHeight(canvasType);
    }

    @Override
    protected float getEyeHeight(@NotNull Pose poseIn, @NotNull EntityDimensions sizeIn) {
        return 0.0F;
    }

    public String getCanvasName() {
        return canvasName;
    }

    public int getCanvasVersion() {
        return this.getEntityData().get(CANVAS_VERSION);
    }

    private void setCanvasVersion(int version) {
        this.getEntityData().set(CANVAS_VERSION, version);
    }

    @Override
    public void dropItem(@Nullable Entity brokenEntity) {
        if (this.level().getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) {
            this.playSound(glass ? SoundEvents.GLASS_BREAK : SoundEvents.PAINTING_BREAK, 1.0F, 1.0F);
            if (brokenEntity instanceof Player player && player.getAbilities().instabuild) {
                return;
            }
            this.spawnAtLocation(getItem());
        }
    }

    @Override
    public ItemStack getItem() {
        ItemStack canvasItem = new ItemStack(ItemCanvas.canvasItemFor(canvasType, glass));
        CompoundTag nbt = new CompoundTag();
        nbt.putString(ItemCanvas.TAG_CANVAS_ID, canvasName);
        nbt.putInt(ItemCanvas.TAG_VERSION, getCanvasVersion());
        // Generation 0 marks an unsigned painting, which the copy recipe must not take for a blank canvas
        nbt.putInt(ItemCanvas.TAG_GENERATION, this.getEntityData().get(CANVAS_GENERATION));
        if (isSigned()) {
            nbt.putString(ItemCanvas.TAG_AUTHOR, this.getEntityData().get(CANVAS_AUTHOR));
            nbt.putString(ItemCanvas.TAG_TITLE, this.getEntityData().get(CANVAS_TITLE));
        }
        Picture picture = PICTURES.get(canvasName);
        if (picture != null) {
            nbt.putIntArray(ItemCanvas.TAG_PIXELS, picture.pixels());
            if (picture.sidePixels().length > 0) {
                nbt.putBoolean(ItemCanvas.TAG_SIDES_ACTIVE, picture.sidesActive());
                nbt.putIntArray(ItemCanvas.TAG_SIDE_PIXELS, picture.sidePixels());
            }
        }

        canvasItem.setTag(nbt);
        return canvasItem;
    }

    @Override
    public void savePainting(ItemStack canvasStack) {
        CompoundTag canvasNBT = canvasStack.getTag();
        if (canvasNBT == null || !canvasName.equals(canvasNBT.getString(ItemCanvas.TAG_CANVAS_ID)) || !canvasNBT.contains(ItemCanvas.TAG_PIXELS)) {
            XercaPaint.LOGGER.warn("Rejected a painting without pixels or with another id for canvas {}", canvasName);
            return;
        }
        // Only the server advances the version, which must grow past every canvas sharing the picture for clients to redraw
        Picture shared = PICTURES.get(canvasName);
        int version = Math.max(getCanvasVersion(), shared == null ? 0 : shared.version()) + 1;
        Picture picture = pictureOf(canvasNBT, version);
        PICTURES.put(canvasName, picture);
        readSignature(canvasNBT);
        // Sent ahead of the version change, so tracking clients already hold the picture when they redraw
        XercaPaint.NETWORK_HANDLER.send(PacketDistributor.TRACKING_ENTITY.with(() -> this), picturePacket(picture));
        setCanvasVersion(version);
    }

    private PictureSendPacket picturePacket(Picture picture) {
        return new PictureSendPacket(canvasName, picture.version(), picture.pixels(), picture.sidesActive(), picture.sidePixels());
    }

    @Override
    public PaintLock getPaintLock() {
        return paintLock;
    }

    @Override
    public boolean hurt(DamageSource damageSource, float amount) {
        if (this.level().isClientSide || paintLock.getPainter() == null || this.isInvulnerableTo(damageSource)) {
            return super.hurt(damageSource, amount);
        }
        paintLock.breakOrDefer(() -> super.hurt(damageSource, amount));
        return true;
    }

    @Override
    public void push(double x, double y, double z) {
        if (paintLock.getPainter() == null || x * x + y * y + z * z <= 0) {
            super.push(x, y, z);
        } else {
            paintLock.breakOrDefer(() -> super.push(x, y, z));
        }
    }

    @Override
    public void move(MoverType moverType, Vec3 movement) {
        if (paintLock.getPainter() == null || movement.lengthSqr() <= 0) {
            super.move(moverType, movement);
        } else {
            paintLock.breakOrDefer(() -> super.move(moverType, movement));
        }
    }

    @Override
    public void tick() {
        this.xo = this.getX();
        this.yo = this.getY();
        this.zo = this.getZ();
        boolean shouldCheckSurvival = this.tickCounter1 == 50;
        this.tickCounter1++;
        if (shouldCheckSurvival && !this.level().isClientSide) {
            this.tickCounter1 = 0;
            if (this.isAlive() && !this.survives()) {
                paintLock.breakOrDefer(() -> {
                    this.remove(RemovalReason.DISCARDED);
                    this.dropItem(null);
                });
            }
        }
        if (!this.level().isClientSide) {
            // Another canvas of the same picture may have advanced it, which this canvas's trackers must redraw too
            Picture shared = PICTURES.get(canvasName);
            if (shared != null && shared.version() > getCanvasVersion()) {
                setCanvasVersion(shared.version());
            }
        }
        paintLock.tick(this);
    }

    @Override
    public void playPlacementSound() {
        this.playSound(glass ? SoundEvents.GLASS_PLACE : SoundEvents.PAINTING_PLACE, 1.0F, 1.0F);
    }

    @Override
    protected void setDirection(@NotNull Direction facingDirectionIn) {
        this.direction = facingDirectionIn;
        if (facingDirectionIn.getAxis().isHorizontal()) {
            this.setXRot(0.0F);
            this.setYRot((this.direction.get2DDataValue() * 90));
        } else {
            this.setXRot((-90 * facingDirectionIn.getAxisDirection().getStep()));
            this.setYRot(0.0F);
        }

        this.xRotO = this.getXRot();
        this.yRotO = this.getYRot();
        this.recalculateBoundingBox();
    }

    private double offs(int l) {
        return l % 32 == 0 ? 0.5D : 0.0D;
    }

    @Override
    protected void recalculateBoundingBox() {
        if (this.direction == null) {
            return;
        }
        AABB boundingBox = this.calculateBoundingBox(this.pos, this.direction);
        Vec3 center = boundingBox.getCenter();
        this.setPosRaw(center.x, center.y, center.z);
        this.setBoundingBox(boundingBox);
    }

    protected AABB calculateBoundingBox(BlockPos pos, Direction direction) {
        double d1 = pos.getX() + 0.5D - direction.getStepX() * 0.46875D;
        double d2 = pos.getY() + 0.5D - direction.getStepY() * 0.46875D;
        double d3 = pos.getZ() + 0.5D - direction.getStepZ() * 0.46875D;

        if (direction.getAxis().isHorizontal()) {
            double d4 = this.offs(this.getWidth());
            double d5 = this.offs(this.getHeight());
            d2 = d2 + d5;
            Direction ccwDirection = direction.getCounterClockWise();
            d1 = d1 + d4 * ccwDirection.getStepX();
            d3 = d3 + d4 * ccwDirection.getStepZ();
        }

        double d6 = this.getWidth();
        double d7 = this.getHeight();
        double d8 = this.getWidth();
        Direction.Axis axis = direction.getAxis();
        switch (axis) {
            case X -> d6 = 1.0D;
            case Y -> d7 = 1.0D;
            case Z -> d8 = 1.0D;
        }

        d6 = d6 / 32.0D;
        d7 = d7 / 32.0D;
        d8 = d8 / 32.0D;
        return new AABB(d1 - d6, d2 - d7, d3 - d8, d1 + d6, d2 + d7, d3 + d8);
    }

    @Override
    public boolean survives() {
        Level level = this.level();
        if (!level.noCollision(this)) {
            return false;
        }
        boolean supported;
        if (this.direction.getAxis().isHorizontal()) {
            supported = wallSupported(level);
        } else {
            BlockPos supportPos = this.pos.relative(this.direction.getOpposite());
            supported = level.getBlockState(supportPos).isFaceSturdy(level, supportPos, this.direction);
        }
        return supported && level.getEntities(this, this.getBoundingBox(), this::blocksPlacement).isEmpty();
    }

    /**
     * Only other canvases may share the rim, since a 1.20.1 painting or item frame pops off when anything hangs in its box
     */
    private boolean blocksPlacement(Entity other) {
        return other instanceof EntityCanvas ? other.getBoundingBox().intersects(this.coexistenceBox()) : HANGING_ENTITY.test(other);
    }

    /**
     * The support check of Forge's patched survives, which also checks every hanging entity in the full bounding box
     */
    private boolean wallSupported(Level level) {
        int blocksWide = Math.max(1, this.getWidth() / 16);
        int blocksHigh = Math.max(1, this.getHeight() / 16);
        BlockPos supportOrigin = this.pos.relative(this.direction.getOpposite());
        Direction along = this.direction.getCounterClockWise();
        BlockPos.MutableBlockPos supportPos = new BlockPos.MutableBlockPos();
        for (int k = 0; k < blocksWide; k++) {
            for (int l = 0; l < blocksHigh; l++) {
                supportPos.set(supportOrigin).move(along, k + (blocksWide - 1) / -2).move(Direction.UP, l + (blocksHigh - 1) / -2);
                BlockState state = level.getBlockState(supportPos);
                if (!Block.canSupportCenter(level, supportPos, this.direction) && !state.isSolid() && !DiodeBlock.isDiode(state)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * The bounding box without its one-pixel rim along the canvas plane, so canvases may overlap there and meet at inner corners
     */
    private AABB coexistenceBox() {
        Direction.Axis axis = this.direction.getAxis();
        return this.getBoundingBox().deflate(axis == Direction.Axis.X ? 0.0D : EDGE_LEEWAY,
                axis == Direction.Axis.Y ? 0.0D : EDGE_LEEWAY, axis == Direction.Axis.Z ? 0.0D : EDGE_LEEWAY);
    }

    @Override
    public @NotNull Vec3 getLightProbePosition(float partialTick) {
        return Vec3.atCenterOf(this.pos);
    }

    public int getRotation() {
        return this.getEntityData().get(ROTATION);
    }

    private void setRotation(int rotation) {
        this.getEntityData().set(ROTATION, rotation % 4);
    }

    /**
     * Whether right clicks leave a square canvas's rotation alone; kept on the placed canvas only, not on its item
     */
    public boolean isRotationLocked() {
        return this.getEntityData().get(CANVAS_ROTATION_LOCKED);
    }

    public void setRotationLocked(boolean locked) {
        this.getEntityData().set(CANVAS_ROTATION_LOCKED, locked);
    }

    @Override
    public @NotNull Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tagCompound) {
        this.pos = new BlockPos(tagCompound.getInt("TileX"), tagCompound.getInt("TileY"), tagCompound.getInt("TileZ"));
        CompoundTag canvasNBT = tagCompound;
        if (tagCompound.contains("canvas")) {
            canvasNBT = tagCompound.getCompound("canvas");
        }
        this.canvasName = canvasNBT.getString(ItemCanvas.TAG_CANVAS_ID);
        int version = canvasNBT.getInt(ItemCanvas.TAG_VERSION);
        this.setCanvasVersion(version);
        this.readSignature(canvasNBT);

        Picture picture = PICTURES.get(canvasName);
        if (picture == null || picture.version < version) {
            PICTURES.put(canvasName, pictureOf(canvasNBT, version));
        }

        this.canvasType = CanvasType.fromByte(tagCompound.getByte("ctype"));
        this.glass = tagCompound.getBoolean("glass");
        if (tagCompound.contains("Facing") && !tagCompound.contains("RealFace")) {
            int facing = tagCompound.getByte("Facing");
            Direction horizontal = Direction.from2DDataValue(facing);
            this.setDirection(horizontal);
        } else {
            this.setDirection(Direction.from3DDataValue(tagCompound.getByte("RealFace")));
        }
        this.setRotation(tagCompound.getByte("Rotation"));
        this.setRotationLocked(tagCompound.getBoolean("RotationLocked"));
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tagCompound) {
        BlockPos blockpos = this.getPos();
        tagCompound.putInt("TileX", blockpos.getX());
        tagCompound.putInt("TileY", blockpos.getY());
        tagCompound.putInt("TileZ", blockpos.getZ());
        tagCompound.putString(ItemCanvas.TAG_CANVAS_ID, canvasName);
        tagCompound.putInt(ItemCanvas.TAG_VERSION, getCanvasVersion());
        if (isSigned()) {
            tagCompound.putString(ItemCanvas.TAG_AUTHOR, this.getEntityData().get(CANVAS_AUTHOR));
            tagCompound.putString(ItemCanvas.TAG_TITLE, this.getEntityData().get(CANVAS_TITLE));
            tagCompound.putInt(ItemCanvas.TAG_GENERATION, this.getEntityData().get(CANVAS_GENERATION));
        }
        tagCompound.putByte("ctype", canvasType.toByte());
        tagCompound.putBoolean("glass", glass);
        tagCompound.putByte("RealFace", (byte) this.direction.get3DDataValue());
        tagCompound.putByte("Rotation", (byte) this.getRotation());
        tagCompound.putBoolean("RotationLocked", isRotationLocked());

        Picture picture = PICTURES.get(canvasName);
        if (picture != null) {
            tagCompound.putIntArray(ItemCanvas.TAG_PIXELS, picture.pixels());
            if (picture.sidePixels().length > 0) {
                tagCompound.putBoolean(ItemCanvas.TAG_SIDES_ACTIVE, picture.sidesActive());
                tagCompound.putIntArray(ItemCanvas.TAG_SIDE_PIXELS, picture.sidePixels());
            }
        }
    }

    @Override
    public void writeSpawnData(FriendlyByteBuf buffer) {
        buffer.writeUtf(canvasName);
        buffer.writeInt(getCanvasVersion());
        buffer.writeInt(direction.get3DDataValue());
        buffer.writeByte(canvasType.toByte());
        buffer.writeBoolean(glass);
        buffer.writeBlockPos(pos); // this has to be written, otherwise pos gets broken
        buffer.writeByte((byte) this.getRotation());
    }

    private void requestPictureIfStale() {
        Picture picture = PICTURES.get(canvasName);
        if (canvasName.isEmpty() || (picture != null && picture.version >= getCanvasVersion())) {
            return;
        }
        if (!isPictureRequested(canvasName)) {
            markPictureRequested(canvasName);
            PictureRequestPacket pack = new PictureRequestPacket(canvasName);
            XercaPaint.NETWORK_HANDLER.sendToServer(pack);
        }
    }

    @Override
    public void readSpawnData(FriendlyByteBuf buffer) {
        canvasName = buffer.readUtf();
        setCanvasVersion(buffer.readInt());
        requestPictureIfStale();
        direction = Direction.from3DDataValue(buffer.readInt());
        canvasType = CanvasType.fromByte(buffer.readByte());
        glass = buffer.readBoolean();
        pos = buffer.readBlockPos();
        setRotation(buffer.readByte());

        setDirection(direction);
    }

    @Override
    public @NotNull InteractionResult interact(@NotNull Player player, @NotNull InteractionHand hand) {
        // A palette opens the editor on an unsigned canvas and the view on a signed one
        if (player.getItemInHand(hand).getItem() instanceof ItemPalette) {
            if (this.level().isClientSide) {
                return InteractionResult.SUCCESS;
            }
            if (!isSigned()) {
                openEditor(player, hand);
            } else if (player instanceof ServerPlayer serverPlayer) {
                NetworkSender.sendToPlayer(serverPlayer, new OpenGuiPacket(this.getId(), true, false, hand));
            }
            return InteractionResult.SUCCESS;
        }
        if (canvasType.isSquare() && !isRotationLocked()) {
            if (!this.level().isClientSide) {
                setRotation(getRotation() + 1);
            }
            return InteractionResult.SUCCESS;
        } else {
            return InteractionResult.PASS;
        }
    }

    private void openEditor(Player player, InteractionHand hand) {
        boolean allowed = paintLock.tryAcquire(player);
        if (player instanceof ServerPlayer serverPlayer) {
            Picture picture = PICTURES.get(canvasName);
            if (allowed && picture != null) {
                // The editor starts from the client's copy of the picture, which must not lag behind
                NetworkSender.sendToPlayer(serverPlayer, picturePacket(picture));
            }
            NetworkSender.sendToPlayer(serverPlayer, new OpenGuiPacket(this.getId(), allowed, true, hand));
        }
    }

    public record Picture(int version, int[] pixels, boolean sidesActive, int[] sidePixels) {
        public Picture {
            pixels = pixels == null ? NO_PIXELS : pixels.clone();
            sidePixels = sidePixels == null ? NO_PIXELS : sidePixels.clone();
        }

        @Override
        public int[] pixels() {
            return pixels.clone();
        }

        @Override
        public int[] sidePixels() {
            return sidePixels.clone();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Picture other)) {
                return false;
            }
            return version == other.version && sidesActive == other.sidesActive
                    && Arrays.equals(pixels, other.pixels)
                    && Arrays.equals(sidePixels, other.sidePixels);
        }

        @Override
        public int hashCode() {
            int result = Integer.hashCode(version);
            result = 31 * result + Arrays.hashCode(pixels);
            result = 31 * result + Boolean.hashCode(sidesActive);
            result = 31 * result + Arrays.hashCode(sidePixels);
            return result;
        }

        @Override
        public @NotNull String toString() {
            return "Picture{" +
                    "version=" + version +
                    ", pixels=" + Arrays.toString(pixels) +
                    ", sidesActive=" + sidesActive +
                    ", sidePixels=" + Arrays.toString(sidePixels) +
                    '}';
        }
    }
}
