package xerca.xercapaint.entity;

import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.Mod;
import xerca.xercapaint.item.ItemCanvas;
import xerca.xercapaint.item.ItemPalette;
import xerca.xercapaint.item.Items;
import xerca.xercapaint.packets.OpenGuiPacket;
import xerca.xercapaint.packets.PictureRequestPacket;
import xerca.xercapaint.packets.PictureSendPacket;

import java.util.*;

public class EntityCanvas extends HangingEntity implements CanvasHolder {
    /**
     * One canvas pixel in blocks
     */
    private static final double EDGE_LEEWAY = 1.0D / 16.0D;
    private final PaintLock paintLock = new PaintLock();
    private int tickCounter1;
    private static final EntityDataAccessor<String> CANVAS_ID = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> CANVAS_VERSION = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> CANVAS_TYPE_KEY = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> CANVAS_ROTATION = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Boolean> CANVAS_ROTATION_LOCKED = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> CANVAS_GLASS = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> CANVAS_SIGNED = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> CANVAS_TITLE = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> CANVAS_AUTHOR = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> CANVAS_GENERATION = SynchedEntityData.defineId(EntityCanvas.class, EntityDataSerializers.INT);
    // Concurrent since the integrated server and the client thread share it in singleplayer
    public static final Map<String, Picture> PICTURES = Maps.newConcurrentMap();
    private static final Set<String> PICTURE_REQUESTS = Sets.newHashSet();

    public EntityCanvas(Level world, ItemStack stack, BlockPos pos, Direction facing, CanvasType canvasType, int rotation) {
        super(Entities.CANVAS, world, pos);
        String id = Objects.requireNonNullElse(stack.get(Items.CANVAS_ID), "");
        int version = stack.getOrDefault(Items.CANVAS_VERSION, 0);
        this.setCanvasID(id);
        this.setVersion(version);
        this.readSignature(stack);
        this.setCanvasType(canvasType);
        this.setGlass(stack.getItem() instanceof ItemCanvas itemCanvas && itemCanvas.isGlass());
        this.setRotation(rotation);
        this.setDirection(facing);

        Picture picture = PICTURES.get(id);
        if (picture == null || picture.version < version) {
            PICTURES.put(id, pictureOf(stack, version));
        }
    }

    private void readSignature(ItemStack stack) {
        String title = stack.get(Items.CANVAS_TITLE);
        String author = stack.get(Items.CANVAS_AUTHOR);
        if (title != null && author != null) {
            setSignature(true, title, author, stack.getOrDefault(Items.CANVAS_GENERATION, 0));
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

    private static Picture pictureOf(ItemStack stack, int version) {
        int[] pixels = new int[0];
        List<Integer> pixelList = stack.get(Items.CANVAS_PIXELS);
        if (pixelList != null) {
            pixels = pixelList.stream().mapToInt(i -> i).toArray();
        }
        boolean sidesActive = stack.getOrDefault(Items.CANVAS_SIDES_ACTIVE, false);
        int[] sidePixels = new int[0];
        List<Integer> sideList = stack.get(Items.CANVAS_SIDE_PIXELS);
        if (sideList != null) {
            sidePixels = sideList.stream().mapToInt(i -> i).toArray();
        }
        return new Picture(version, pixels, sidesActive, sidePixels);
    }

    public EntityCanvas(EntityType<EntityCanvas> entityCanvasEntityType, Level level) {
        super(entityCanvasEntityType, level);
        clientPictureInit(level);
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

    private void clientPictureInit(Level level) {
        if (!level.isClientSide) {
            return;
        }

        String canvasID = getCanvasID();
        int version = getVersion();
        if (!canvasID.isEmpty() && version > 0) {
            Picture picture = PICTURES.get(getCanvasID());
            if ((picture == null || picture.version < getVersion()) && !isPictureRequested(canvasID)) {
                markPictureRequested(canvasID);
                PacketDistributor.sendToServer(new PictureRequestPacket(canvasID));
            }
        }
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

    @Override
    protected void defineSynchedData(SynchedEntityData.@NotNull Builder builder) {
        builder.define(CANVAS_ID, "");
        builder.define(CANVAS_VERSION, 0);
        builder.define(CANVAS_TYPE_KEY, (byte) 0);
        builder.define(CANVAS_ROTATION, (byte) 0);
        builder.define(CANVAS_ROTATION_LOCKED, false);
        builder.define(CANVAS_GLASS, false);
        builder.define(CANVAS_SIGNED, false);
        builder.define(CANVAS_TITLE, "");
        builder.define(CANVAS_AUTHOR, "");
        builder.define(CANVAS_GENERATION, 0);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        if (CANVAS_TYPE_KEY.equals(key)) {
            this.recalculateBoundingBox();
        } else if (CANVAS_ID.equals(key) || CANVAS_VERSION.equals(key)) {
            clientPictureInit(this.level());
        }
    }

    public int getWidth() {
        return CanvasType.getWidth(requireCanvasType());
    }

    public int getHeight() {
        return CanvasType.getHeight(requireCanvasType());
    }

    @Override
    public void dropItem(@Nullable Entity brokenEntity) {
        if (this.level().getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) {
            this.playSound(isGlass() ? SoundEvents.GLASS_BREAK : SoundEvents.PAINTING_BREAK, 1.0F, 1.0F);
            if (brokenEntity instanceof Player playerEntity && playerEntity.getAbilities().instabuild) {
                return;
            }
            this.spawnAtLocation(getItem());
        }
    }

    @Override
    public ItemStack getItem() {
        ItemStack canvasItem = new ItemStack(ItemCanvas.canvasItemFor(requireCanvasType(), isGlass()));

        canvasItem.set(Items.CANVAS_ID, getCanvasID());
        canvasItem.set(Items.CANVAS_VERSION, getVersion());
        // Generation 0 marks an unsigned painting, which the copy recipe must not take for a blank canvas
        canvasItem.set(Items.CANVAS_GENERATION, this.getEntityData().get(CANVAS_GENERATION));
        if (isSigned()) {
            canvasItem.set(Items.CANVAS_AUTHOR, this.getEntityData().get(CANVAS_AUTHOR));
            canvasItem.set(Items.CANVAS_TITLE, this.getEntityData().get(CANVAS_TITLE));
        }
        ItemCanvas.updateStackSize(canvasItem);
        Picture picture = PICTURES.get(getCanvasID());
        if (picture != null) {
            canvasItem.set(Items.CANVAS_PIXELS, Arrays.stream(picture.pixels).boxed().toList());
            if (picture.sidePixels().length > 0) {
                canvasItem.set(Items.CANVAS_SIDES_ACTIVE, picture.sidesActive());
                canvasItem.set(Items.CANVAS_SIDE_PIXELS, Arrays.stream(picture.sidePixels()).boxed().toList());
            }
        }
        return canvasItem;
    }

    @Override
    public void savePainting(ItemStack canvasStack) {
        String canvasId = getCanvasID();
        if (!canvasId.equals(canvasStack.get(Items.CANVAS_ID)) || !canvasStack.has(Items.CANVAS_PIXELS)) {
            Mod.LOGGER.warn("Rejected a painting without pixels or with another id for canvas {}", canvasId);
            return;
        }
        // Only the server advances the version, which must grow past every canvas sharing the picture for clients to redraw
        Picture shared = PICTURES.get(canvasId);
        int version = Math.max(getVersion(), shared == null ? 0 : shared.version()) + 1;
        Picture picture = pictureOf(canvasStack, version);
        PICTURES.put(canvasId, picture);
        readSignature(canvasStack);
        // Sent ahead of the version change, so tracking clients already hold the picture when they redraw
        PictureSendPacket packet = picturePacket(picture);
        PacketDistributor.sendToPlayersTrackingEntity(this, packet);
        setVersion(version);
    }

    private PictureSendPacket picturePacket(Picture picture) {
        return new PictureSendPacket(getCanvasID(), picture.version(), picture.pixels(), picture.sidesActive(), picture.sidePixels());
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
            Picture shared = PICTURES.get(getCanvasID());
            if (shared != null && shared.version() > getVersion()) {
                setVersion(shared.version());
            }
        }
        paintLock.tick(this);
    }

    @Override
    public void playPlacementSound() {
        this.playSound(isGlass() ? SoundEvents.GLASS_PLACE : SoundEvents.PAINTING_PLACE, 1.0F, 1.0F);
    }

    @Override
    protected void setDirection(Direction facingDirectionIn) {
        this.direction = facingDirectionIn;
        if (facingDirectionIn.getAxis().isHorizontal()) {
            this.setXRot(0.0F);
            this.setYRot((facingDirectionIn.get2DDataValue() * 90));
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
    public void moveTo(double x, double y, double z, float yRot, float xRot) {
        this.setPos(x, y, z);
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        this.setPos(x, y, z);
    }

    @Override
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
            supported = BlockPos.betweenClosedStream(this.calculateSupportBox()).allMatch(supportPos -> {
                // NeoForge also lets anything that can hold a block's centre on that face support it
                BlockState state = level.getBlockState(supportPos);
                return Block.canSupportCenter(level, supportPos, this.direction) || state.isSolid() || DiodeBlock.isDiode(state);
            });
        } else {
            BlockPos supportPos = this.pos.relative(this.direction.getOpposite());
            supported = level.getBlockState(supportPos).isFaceSturdy(level, supportPos, this.direction);
        }
        return supported && level.getEntities(this, this.getBoundingBox(), this::blocksPlacement).isEmpty();
    }

    /**
     * Only other canvases may share the rim, since a 1.21.1 painting or item frame pops off when anything hangs in its box
     */
    private boolean blocksPlacement(Entity other) {
        return other instanceof EntityCanvas ? other.getBoundingBox().intersects(this.coexistenceBox()) : HANGING_ENTITY.test(other);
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
    public Vec3 getLightProbePosition(float partialTick) {
        return Vec3.atCenterOf(this.pos);
    }

    public int getRotation() {
        return this.getEntityData().get(CANVAS_ROTATION);
    }

    private void setRotation(int rotation) {
        this.getEntityData().set(CANVAS_ROTATION, (byte) (rotation % 4));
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

    public String getCanvasID() {
        return this.getEntityData().get(CANVAS_ID);
    }

    private void setCanvasID(String canvasID) {
        this.getEntityData().set(CANVAS_ID, canvasID);
    }

    public int getVersion() {
        return this.getEntityData().get(CANVAS_VERSION);
    }

    private void setVersion(int version) {
        this.getEntityData().set(CANVAS_VERSION, version);
    }

    public CanvasType getCanvasType() {
        return CanvasType.fromByte(this.getEntityData().get(CANVAS_TYPE_KEY));
    }

    public byte getCanvasTypeKey() {
        return this.getEntityData().get(CANVAS_TYPE_KEY);
    }

    private void setCanvasType(CanvasType canvasType) {
        this.getEntityData().set(CANVAS_TYPE_KEY, canvasType.toByte());
    }

    public boolean isGlass() {
        return this.getEntityData().get(CANVAS_GLASS);
    }

    private void setGlass(boolean glass) {
        this.getEntityData().set(CANVAS_GLASS, glass);
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket(ServerEntity entity) {
        return new ClientboundAddEntityPacket(this, this.direction.get3DDataValue(), this.getPos());
    }

    @Override
    public void recreateFromPacket(ClientboundAddEntityPacket packet) {
        super.recreateFromPacket(packet);
        this.setDirection(Direction.from3DDataValue(packet.getData()));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tagCompound) {
        this.pos = new BlockPos(tagCompound.getInt("TileX"), tagCompound.getInt("TileY"), tagCompound.getInt("TileZ"));
        CompoundTag canvasNBT = tagCompound;
        if (tagCompound.contains("canvas")) {
            canvasNBT = tagCompound.getCompound("canvas");
        }
        String canvasId = canvasNBT.getString("name");
        this.setCanvasID(canvasId);
        int version = canvasNBT.getInt("v");
        this.setVersion(version);
        if (canvasNBT.contains("author") && canvasNBT.contains("title")) {
            setSignature(true, canvasNBT.getString("title"), canvasNBT.getString("author"), canvasNBT.getInt("generation"));
        } else {
            setSignature(false, "", "", 0);
        }

        Picture picture = PICTURES.get(canvasId);
        if (picture == null || picture.version < version) {
            boolean sidesActive = canvasNBT.getBoolean("sidesActive");
            int[] sidePixels = canvasNBT.getIntArray("sidePixels");
            PICTURES.put(canvasId, new Picture(version, canvasNBT.getIntArray("pixels"), sidesActive, sidePixels));
        }

        this.setCanvasType(CanvasType.fromByte(tagCompound.getByte("ctype")));
        this.setGlass(tagCompound.getBoolean("glass"));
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
        tagCompound.putString("name", getCanvasID());
        tagCompound.putInt("v", getVersion());
        if (isSigned()) {
            tagCompound.putString("author", this.getEntityData().get(CANVAS_AUTHOR));
            tagCompound.putString("title", this.getEntityData().get(CANVAS_TITLE));
            tagCompound.putInt("generation", this.getEntityData().get(CANVAS_GENERATION));
        }
        tagCompound.putByte("ctype", getCanvasTypeKey());
        tagCompound.putBoolean("glass", isGlass());
        tagCompound.putByte("RealFace", (byte) this.direction.get3DDataValue());
        tagCompound.putByte("Rotation", (byte) this.getRotation());
        tagCompound.putBoolean("RotationLocked", isRotationLocked());

        Picture picture = PICTURES.get(getCanvasID());
        if (picture != null) {
            tagCompound.putIntArray("pixels", picture.pixels);
            if (picture.sidePixels().length > 0) {
                tagCompound.putBoolean("sidesActive", picture.sidesActive());
                tagCompound.putIntArray("sidePixels", picture.sidePixels());
            }
        }
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        // A palette opens the editor on an unsigned canvas and the view on a signed one
        if (player.getItemInHand(hand).getItem() instanceof ItemPalette) {
            if (this.level().isClientSide) {
                return InteractionResult.SUCCESS;
            }
            if (!isSigned()) {
                openEditor(player, hand);
            } else if (player instanceof ServerPlayer serverPlayer) {
                PacketDistributor.sendToPlayer(serverPlayer, new OpenGuiPacket(this.getId(), true, false, hand));
            }
            return InteractionResult.SUCCESS;
        }
        if (this.requireCanvasType().isSquare() && !isRotationLocked()) {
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
            Picture picture = PICTURES.get(getCanvasID());
            if (allowed && picture != null) {
                // The editor starts from the client's copy of the picture, which must not lag behind
                PacketDistributor.sendToPlayer(serverPlayer, picturePacket(picture));
            }
            PacketDistributor.sendToPlayer(serverPlayer, new OpenGuiPacket(this.getId(), allowed, true, hand));
        }
    }

    public record Picture(int version, int[] pixels, boolean sidesActive, int[] sidePixels) {
        public Picture {
            pixels = pixels.clone();
            sidePixels = sidePixels.clone();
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
            if (this == o) return true;
            if (!(o instanceof Picture(
                    int otherVersion, int[] otherPixels, boolean otherSidesActive, int[] otherSidePixels
            )))
                return false;
            return version == otherVersion && sidesActive == otherSidesActive
                    && java.util.Arrays.equals(pixels, otherPixels)
                    && java.util.Arrays.equals(sidePixels, otherSidePixels);
        }

        @Override
        public int hashCode() {
            int result = Integer.hashCode(version);
            result = 31 * result + java.util.Arrays.hashCode(pixels);
            result = 31 * result + Boolean.hashCode(sidesActive);
            result = 31 * result + java.util.Arrays.hashCode(sidePixels);
            return result;
        }

        @Override
        public String toString() {
            return "Picture{" +
                    "version=" + version +
                    ", pixels=" + java.util.Arrays.toString(pixels) +
                    ", sidesActive=" + sidesActive +
                    ", sidePixels=" + java.util.Arrays.toString(sidePixels) +
                    '}';
        }
    }

    private CanvasType requireCanvasType() {
        return java.util.Objects.requireNonNull(this.getCanvasType(), "Canvas type");
    }
}
