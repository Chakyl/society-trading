package io.github.chakyl.societytrading.screen;

import dev.ithundxr.createnumismatics.Numismatics;
import dev.ithundxr.createnumismatics.content.backend.BankAccount;
import dev.ithundxr.createnumismatics.content.backend.ReasonHolder;
import dev.ithundxr.createnumismatics.registry.NumismaticsTags;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import io.github.chakyl.societytrading.SocietyTrading;
import io.github.chakyl.societytrading.data.Shop;
import io.github.chakyl.societytrading.data.ShopAppearance;
import io.github.chakyl.societytrading.data.ShopRegistry;
import io.github.chakyl.societytrading.network.ClientBoundBalancePacket;
import io.github.chakyl.societytrading.network.PacketHandler;
import io.github.chakyl.societytrading.registry.ModElements;
import io.github.chakyl.societytrading.tradelimits.TradeLimit;
import io.github.chakyl.societytrading.trading.ShopOffer;
import io.github.chakyl.societytrading.trading.ShopOffers;
import io.github.chakyl.societytrading.util.GeneralUtils;
import io.github.chakyl.societytrading.util.ItemHash;
import io.github.chakyl.societytrading.util.ShopData;
import it.unimi.dsi.fastutil.Pair;
import it.unimi.dsi.fastutil.objects.Object2IntOpenCustomHashMap;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.*;
import java.util.stream.IntStream;

import static io.github.chakyl.numismaticsutils.utils.CurioUtils.getCardCurio;

public class ShopMenu extends AbstractContainerMenu {
    private final Level level;
    private final int containerId;
    private final Player player;
    private final UUID targetUUID;
    private Shop shop;
    private final ResultContainer result = new ResultContainer();
    private final Slot resultSlot;
    private final Container playerInventory;
    private ShopOffer selectedTrade;
    private ShopOffers trades;
    private int quickSlotIteration = 0;
    private int playerBalance = 0;
    private long lastSoundTime;
    protected final DataSlot selectedTradeSlot = DataSlot.standalone();
    private String previousSelector;

    public ShopMenu(int pContainerId, Inventory pPlayerInventory) {
        this(ModElements.Menus.SHOP_MENU.get(), pContainerId, pPlayerInventory, null, null, null);
    }

    public ShopMenu(MenuType<?> type, int pContainerId, Inventory pPlayerInventory, String shopID, UUID pTargetUUID, String pPreviousSelector) {
        super(type, pContainerId);
        if (shopID != null) {
            DynamicHolder<Shop> shop = ShopRegistry.INSTANCE.holder(ResourceLocation.parse("society_trading:" + shopID));
            this.shop = shop.get();
            this.trades = ShopData.getFilteredTrades(this.shop.trades(), this.shop.randomSets(), pPlayerInventory.player, pTargetUUID);
        } else {
            this.shop = null;
            this.trades = null;
        }
        this.player = pPlayerInventory.player;
        this.level = pPlayerInventory.player.level();
        this.targetUUID = pTargetUUID;
        this.previousSelector = pPreviousSelector;
        this.playerInventory = pPlayerInventory;
        this.playerBalance = fetchPlayerBalance();
        this.containerId = pContainerId;

        this.resultSlot = initializeSlots(pPlayerInventory);

        this.addDataSlot(selectedTradeSlot);
        this.broadcastChanges();
    }

    private Slot initializeSlots(Inventory pPlayerInventory) {
        int offset = this instanceof ThinShopMenu ? 0 : 80;
        for (int i = 0; i < 3; ++i) {
            for (int j = 0; j < 9; ++j) {
                this.addSlot(new Slot(pPlayerInventory, j + i * 9 + 9, offset + 8 + j * 18, 144 + i * 18));
            }
        }

        for (int k = 0; k < 9; ++k) {
            this.addSlot(new Slot(pPlayerInventory, k, offset + 8 + k * 18, 202));
        }
        return this.addSlot(new ShopResultSlot(this.result, 0, offset + 196, 148));
    }

    @Override
    public void broadcastChanges() {
        this.updateResultSlot();
        super.broadcastChanges();
    }

    public void setSelectedTradesToFirst() {
        this.setSelectedTrade(this.trades.get(0));
    }

    public void setSelectedTrade(ShopOffer offer) {
        this.selectedTrade = offer;
        int syncIndex = this.trades.indexOf(offer);
        this.selectedTradeSlot.set(Math.max(syncIndex, 0));
    }

    public String getPreviousSelector() {
        return this.previousSelector;
    }

    public ShopOffer getSelectedTrade() {
        return selectedTrade;
    }

    public boolean clickTradeById(Player player, String tradeId) {
        if (tradeId == null || this.trades == null) return false;
        for (ShopOffer offer : this.trades) {
            if (tradeId.equals(offer.getTradeId())) {
                this.setSelectedTrade(offer);
                this.quickSlotIteration = 0;
                this.updateResultSlot();
                return true;
            }
        }
        return false;
    }

    public void updateResultSlot() {
        if (!this.level.isClientSide()) {
            if (this.selectedTrade != null && this.trades.contains(this.selectedTrade)) {
                if (this.canTradeFor(this.selectedTrade)) {
                    ItemStack result = this.selectedTrade.getResult();
                    this.resultSlot.set(result.copy());
                } else {
                    this.resultSlot.set(ItemStack.EMPTY);
                }
            } else {
                this.resultSlot.set(ItemStack.EMPTY);
            }
            super.broadcastChanges();
        }
    }


    public boolean canTradeForSelected() {
        return !this.resultSlot.getItem().isEmpty();
    }

    private boolean canTradeFor(ShopOffer selectedTrade) {
        if (GeneralUtils.atTradeLimit(this.player, selectedTrade)) {
            return false;
        }
        return this.getConsumedMaterialItems(selectedTrade) != null && GeneralUtils.canAffordOrNotRelevant(selectedTrade, this.fetchPlayerBalance());
    }

    public void trade(ShopOffer offer, Inventory pPlayerInventory) {
        Map<Item, Integer> items = this.getConsumedMaterialItems(offer);
        if (items != null) {
            this.removeItems(items, pPlayerInventory, offer);
        }
        if (this.playerBalance > 0 && offer.hasNumismaticsCost()) {
            this.getPlayerAccount().deduct(offer.getNumismaticsCost(), ReasonHolder.IGNORED);
            this.updateBalance();
        }
        if (offer.getLimit() > 0) {
            TradeLimit tradeLimitsData = this.player.getData(ModElements.Attachments.TRADE_LIMITS.get());
            int existingLimit = tradeLimitsData.getData(offer.getTradeId());
            if (existingLimit == 0) {
                tradeLimitsData.setData(offer.getTradeId(), 1);
            } else {
                tradeLimitsData.setData(offer.getTradeId(), 1 + existingLimit);
            }
        }

    }

    private boolean hasItemWithComponents(Inventory pPlayerInventory, Item item, DataComponentPatch components) {
        List<Pair<Container, Runnable>> foundItems = new ArrayList<>();
        IntStream.range(0, pPlayerInventory.getContainerSize()).forEach(slot -> {
            ItemStack stack = pPlayerInventory.getItem(slot);
            if (stack.isEmpty() || stack.isDamaged())
                return;
            if (stack.getItem() == item && stack.getComponentsPatch() != null && stack.getComponentsPatch().equals(components))
                foundItems.add(Pair.of(pPlayerInventory, () -> stack.setCount(0)));
        });
        return !foundItems.isEmpty();
    }

    private void removeItems(Map<Item, Integer> items, Inventory pPlayerInventory, ShopOffer offer) {
        List<Pair<Container, Runnable>> transactions = new ArrayList<>();
        IntStream.range(0, pPlayerInventory.getContainerSize()).forEach(slot -> {
            boolean offerIsExact = true;
            ItemStack stack = pPlayerInventory.getItem(slot);
            if (stack.isEmpty() || stack.isDamaged())
                return;
            Item item = stack.getItem();
            Integer count = items.get(item);
            if (count != null) {
                if (!offer.getCostA().getComponentsPatch().isEmpty() && item == offer.getCostA().getItem()) {
                    if (stack.getComponentsPatch().isEmpty()) offerIsExact = false;
                    else if (!stack.getComponentsPatch().equals(offer.getCostA().getComponentsPatch()))
                        offerIsExact = false;
                }
                if (!offer.getCostB().getComponentsPatch().isEmpty() && item == offer.getCostB().getItem()) {
                    if (stack.getComponentsPatch().isEmpty()) offerIsExact = false;
                    else if (!stack.getComponentsPatch().equals(offer.getCostB().getComponentsPatch()))
                        offerIsExact = false;
                }
                if (offerIsExact) {
                    if (stack.getCount() < count) {
                        count -= stack.getCount();
                        items.put(item, count);
                        transactions.add(Pair.of(pPlayerInventory, () -> stack.setCount(0)));
                    } else {
                        Integer finalCount = count;
                        transactions.add(Pair.of(pPlayerInventory, () -> stack.shrink(finalCount)));
                        items.remove(item);
                    }
                }
            }
        });
        if (items.isEmpty()) {
            transactions.forEach(pair -> {
                pair.right().run();
                pair.left().setChanged();
            });
        }
    }


    public static Map<Item, Integer> countItems(Container pPlayerInventory) {
        Map<Item, Integer> map = new Object2IntOpenCustomHashMap<>(ItemHash.INSTANCE);
        IntStream.range(0, pPlayerInventory.getContainerSize()).forEach(slot -> {
            ItemStack stack = pPlayerInventory.getItem(slot);
            if (stack.isEmpty()) return;
            map.merge(stack.getItem(), stack.getCount(), Integer::sum);
        });

        return map;
    }

    private Map<Item, Integer> addConsumedMaterial(Map<Item, Integer> materials, Map<Item, Integer> counts, ItemStack stack) {
        if (this.playerBalance > 0 && stack.is(NumismaticsTags.AllItemTags.COINS.tag)) return materials;
        int remaining = stack.getCount();
        Item item = stack.getItem();
        int count = counts.getOrDefault(item, 0);
        count -= materials.getOrDefault(item, 0);
        if (count > 0) {
            if (!stack.getComponentsPatch().isEmpty()) {
                if (!hasItemWithComponents(this.player.getInventory(), item, stack.getComponentsPatch())) return null;
            }
            if (count >= remaining) {
                materials.merge(item, remaining, Integer::sum);
                remaining = 0;
            } else {

                materials.merge(item, count, Integer::sum);
                remaining -= count;
            }
        }
        if (remaining > 0) {
            return null;
        }
        return materials;
    }

    @Nullable
    private Map<Item, Integer> getConsumedMaterialItems(ShopOffer offer) {
        Map<Item, Integer> counts = countItems(this.playerInventory);
        Map<Item, Integer> materials = new HashMap<>();
        materials = addConsumedMaterial(materials, counts, offer.getCostA());
        if (materials == null) return null;
        return addConsumedMaterial(materials, counts, offer.getCostB());
    }

    /**
     * Determines whether supplied player can use this container
     */
    @Override
    public boolean stillValid(Player pPlayer) {
        return true;
    }

    /**
     * Called to determine if the current slot is valid for the stack merging (double-click) code. The stack passed in is
     * null for the initial slot that was double-clicked.
     */
    public boolean canTakeItemForPickAll(ItemStack pStack, Slot pSlot) {
        return pSlot != this.resultSlot && super.canTakeItemForPickAll(pStack, pSlot);
    }

    // evil
    @Override
    public ItemStack quickMoveStack(Player pPlayer, int pIndex) {
        ItemStack stack = ItemStack.EMPTY;
        Slot slot = this.slots.get(pIndex);

        if (slot.hasItem() && this.quickSlotIteration < slot.getItem().getMaxStackSize() / slot.getItem().getCount()) {
            this.quickSlotIteration++;
            ItemStack slotStack = slot.getItem();
            stack = slotStack.copy();

            if (pIndex == this.resultSlot.index) {
                Item item = slotStack.getItem();
                item.onCraftedBy(slotStack, pPlayer.level(), pPlayer);

                if (!this.moveItemStackTo(slotStack, 0, this.slots.size() - 1, true)) {
                    return ItemStack.EMPTY;
                }
                slot.onQuickCraft(slotStack, stack);
            } else {
                if (pIndex < 27) {
                    if (!this.moveItemStackTo(slotStack, 27, this.slots.size(), false)) {
                        return ItemStack.EMPTY;
                    }
                } else {
                    if (!this.moveItemStackTo(slotStack, 0, 27, false)) {
                        return ItemStack.EMPTY;
                    }
                }
            }

            if (slotStack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }

            if (slotStack.getCount() == stack.getCount()) {
                return ItemStack.EMPTY;
            }

            slot.onTake(pPlayer, slotStack);
            this.broadcastChanges();
        } else {
            this.quickSlotIteration = 0;
        }

        return stack;
    }

    /**
     * Called when the container is closed.
     */
    public void removed(Player pPlayer) {
        super.removed(pPlayer);
    }

    /**
     * {@link ClientPacketListener} uses this to set offers for the client side
     * MerchantContainer.
     */
    public void setShop(Shop shop) {
        this.shop = shop;
    }

    public void filterOffers(String searchQuery) {
        ShopOffers availableTrades = ShopData.getFilteredTrades(this.shop.trades(), this.shop.randomSets(), this.player, this.targetUUID);
        if (searchQuery.isEmpty()) this.trades = availableTrades;
        else this.trades = ShopData.getSearchedTrades(availableTrades, searchQuery);
    }

    public ShopOffers getOffers() {
        return this.trades;
    }

    public void syncPlayerBalance() {
        if (!this.level.isClientSide()) {
            PacketHandler.sendToPlayer(new ClientBoundBalancePacket(this.getPlayerBalance()), (ServerPlayer) this.player);
        }
    }

    public void updateBalance() {
        int balance = this.fetchPlayerBalance();
        this.setPlayerBalance(balance);
        if (!this.level.isClientSide()) {
            PacketHandler.sendToPlayer(new ClientBoundBalancePacket(balance), (ServerPlayer) this.player);
        }
    }

    private BankAccount getPlayerAccount() {
        if (this.player == null) return null;
        BankAccount account = null;
        if (SocietyTrading.NUMISMATICS_UTILS_INSTALLED) {
            UUID cardUUID = getCardCurio(player);
            if (cardUUID != null) {
                account = Numismatics.BANK.getAccount(cardUUID);
            } else return null;
        } else {
            account = Numismatics.BANK.getAccount(this.player.getUUID());
        }
        if (account == null || !account.isAuthorized(this.player.getUUID())) return null;
        return account;
    }

    public int fetchPlayerBalance() {
        if (!SocietyTrading.NUMISMATICS_INSTALLED || this.level.isClientSide()) return 0;
        if (this.player == null) return 0;
        BankAccount account = this.getPlayerAccount();
        if (account == null) return 0;
        return account.getBalance();
    }

    public int getPlayerBalance() {
        return this.playerBalance;
    }

    public void setPlayerBalance(int balance) {
        this.playerBalance = balance;
    }

    public String getTexture() {
        if (this.shop == null) return null;
        return this.shop.shopAppearance().getTexture();
    }

    public class ShopResultSlot extends Slot {
        public ShopResultSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public void onTake(Player player, ItemStack stack) {
            stack.onCraftedBy(player.level(), player, stack.getCount());
            if (!player.level().isClientSide() && ShopMenu.this.selectedTrade != null) {
                if (ShopMenu.this.canTradeFor(ShopMenu.this.selectedTrade)) {
                    ShopMenu.this.trade(ShopMenu.this.selectedTrade, player.getInventory());
                } else {
                    this.set(ItemStack.EMPTY);
                }
            }

            ShopMenu.this.updateResultSlot();
            long time = level.getGameTime();
            if (ShopMenu.this.lastSoundTime != time) {
                ShopMenu.this.lastSoundTime = time;
                ShopAppearance appearance = ShopMenu.this.shop.shopAppearance();
                level.playSound(null, player, appearance.getPurchaseSound().getDelegate().value(), SoundSource.BLOCKS, appearance.getPurchaseSoundVolume(), Mth.randomBetween(player.level().getRandom(), appearance.isVaryPurchaseSound() ? 1.2F : 1F, appearance.isVaryPurchaseSound() ? 0.0F : 1F));
            }

            this.set(stack);
            super.onTake(player, stack);
        }

        @Override
        public void onQuickCraft(ItemStack pOldStack, ItemStack pNewStack) {
            int i = pNewStack.getCount() - pOldStack.getCount();
            if (i > 0) {
                this.onQuickCraft(pNewStack, i);
            }
        }
    }
}