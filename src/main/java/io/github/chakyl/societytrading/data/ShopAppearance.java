package io.github.chakyl.societytrading.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

public class ShopAppearance {
    private String displayType;
    private String texture;
    private Holder<SoundEvent> purchaseSound;
    private float purchaseSoundVolume;
    private boolean varyPurchaseSound;

    public ShopAppearance(String displayType, String texture,  Holder<SoundEvent> purchaseSound, float purchaseSoundVolume, boolean varyPurchaseSound) {
        this.displayType = displayType;
        this.texture = texture;
        this.purchaseSound = purchaseSound;
        this.purchaseSoundVolume = purchaseSoundVolume;
        this.varyPurchaseSound = varyPurchaseSound;
    }

    public ShopAppearance() {
    }

    public String getTexture() {
        return texture;
    }

    public void setTexture(String texture) {
        this.texture = texture;
    }

    public String getDisplayType() {
        return displayType;
    }

    public void setDisplayType(String displayType) {
        this.displayType = displayType;
    }

    public boolean isVaryPurchaseSound() {
        return varyPurchaseSound;
    }

    public void setVaryPurchaseSound(boolean varyPurchaseSound) {
        this.varyPurchaseSound = varyPurchaseSound;
    }

    public Holder<SoundEvent> getPurchaseSound() {
        return purchaseSound;
    }

    public void setPurchaseSound(Holder<SoundEvent> purchaseSound) {
        this.purchaseSound = purchaseSound;
    }


    public float getPurchaseSoundVolume() {
        return purchaseSoundVolume;
    }

    public void setPurchaseSoundVolume(float purchaseSoundVolume) {
        this.purchaseSoundVolume = purchaseSoundVolume;
    }
    public static final Codec<ShopAppearance> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.STRING.optionalFieldOf("display_type", "default").forGetter(ShopAppearance::getDisplayType),
            Codec.STRING.fieldOf("texture").forGetter(ShopAppearance::getTexture),
            BuiltInRegistries.SOUND_EVENT.holderByNameCodec().optionalFieldOf("purchase_sound", BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.ITEM_PICKUP)).forGetter(ShopAppearance::getPurchaseSound),
            Codec.FLOAT.optionalFieldOf("purchase_sound_volume", 0.2f).forGetter(ShopAppearance::getPurchaseSoundVolume),
            Codec.BOOL.optionalFieldOf("vary_purchase_sound", true).forGetter(ShopAppearance::isVaryPurchaseSound)
    ).apply(inst, ShopAppearance::new));
}