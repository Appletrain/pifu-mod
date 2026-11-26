/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  it.unimi.dsi.fastutil.doubles.Double2ObjectMap$Entry
 *  it.unimi.dsi.fastutil.doubles.Double2ObjectRBTreeMap
 *  javax.annotation.Nonnull
 *  net.minecraft.resources.ResourceLocation
 *  org.joml.Vector3f
 *  org.joml.Vector3fc
 */
package com.pifu.knife.api.client.animation;

import com.pifu.knife.api.client.animation.AnimationChannelContent;
import com.pifu.knife.api.client.animation.AnimationController;
import com.pifu.knife.api.client.animation.AnimationListener;
import com.pifu.knife.api.client.animation.AnimationListenerSupplier;
import com.pifu.knife.api.client.animation.AnimationSoundChannelContent;
import com.pifu.knife.api.client.animation.ObjectAnimation;
import com.pifu.knife.api.client.animation.ObjectAnimationChannel;
import com.pifu.knife.api.client.animation.ObjectAnimationSoundChannel;
import com.pifu.knife.api.client.animation.interpolator.CustomInterpolator;
import com.pifu.knife.api.client.animation.interpolator.InterpolatorUtil;
import com.pifu.knife.client.resource.pojo.animation.bedrock.AnimationBone;
import com.pifu.knife.client.resource.pojo.animation.bedrock.AnimationKeyframes;
import com.pifu.knife.client.resource.pojo.animation.bedrock.BedrockAnimation;
import com.pifu.knife.client.resource.pojo.animation.bedrock.BedrockAnimationFile;
import com.pifu.knife.client.resource.pojo.animation.bedrock.SoundEffectKeyframes;
import com.pifu.knife.util.math.MathUtil;
import it.unimi.dsi.fastutil.doubles.Double2ObjectMap;
import it.unimi.dsi.fastutil.doubles.Double2ObjectRBTreeMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public class Animations {
    public static AnimationController createControllerFromBedrock(BedrockAnimationFile animationFile, AnimationListenerSupplier supplier) {
        return new AnimationController(Animations.createAnimationFromBedrock(animationFile), supplier);
    }

    public static List<ObjectAnimation> createAnimationFromBedrock(BedrockAnimationFile animationFile) {
        ArrayList<ObjectAnimation> result = new ArrayList<ObjectAnimation>();
        for (Map.Entry<String, BedrockAnimation> animationEntry : animationFile.getAnimations().entrySet()) {
            SoundEffectKeyframes soundEffectKeyframes;
            ObjectAnimation animation = new ObjectAnimation(animationEntry.getKey());
            BedrockAnimation bedrockAnimation = animationEntry.getValue();
            if (bedrockAnimation.getBones() != null) {
                for (Map.Entry<String, AnimationBone> boneEntry : bedrockAnimation.getBones().entrySet()) {
                    AnimationBone bone = boneEntry.getValue();
                    AnimationKeyframes translationKeyframes = bone.getPosition();
                    AnimationKeyframes rotationKeyframes = bone.getRotation();
                    AnimationKeyframes scaleKeyframes = bone.getScale();
                    if (translationKeyframes != null) {
                        ObjectAnimationChannel translationChannel = new ObjectAnimationChannel(ObjectAnimationChannel.ChannelType.TRANSLATION);
                        translationChannel.node = boneEntry.getKey();
                        translationChannel.interpolator = new CustomInterpolator();
                        Animations.writeBedrockTranslation(translationChannel, bone.getPosition());
                        translationChannel.interpolator.compile(translationChannel.content);
                        animation.addChannel(translationChannel);
                    }
                    if (rotationKeyframes != null) {
                        ObjectAnimationChannel rotationChannel = new ObjectAnimationChannel(ObjectAnimationChannel.ChannelType.ROTATION);
                        rotationChannel.node = boneEntry.getKey();
                        rotationChannel.interpolator = new CustomInterpolator();
                        Animations.writeBedrockRotation(rotationChannel, bone.getRotation());
                        rotationChannel.interpolator.compile(rotationChannel.content);
                        animation.addChannel(rotationChannel);
                    }
                    if (scaleKeyframes == null) continue;
                    ObjectAnimationChannel scaleChannel = new ObjectAnimationChannel(ObjectAnimationChannel.ChannelType.SCALE);
                    scaleChannel.node = boneEntry.getKey();
                    scaleChannel.interpolator = new CustomInterpolator();
                    Animations.writeBedrockScale(scaleChannel, bone.getScale());
                    scaleChannel.interpolator.compile(scaleChannel.content);
                    animation.addChannel(scaleChannel);
                }
            }
            if ((soundEffectKeyframes = bedrockAnimation.getSoundEffects()) != null) {
                ObjectAnimationSoundChannel soundChannel = new ObjectAnimationSoundChannel();
                soundChannel.content = new AnimationSoundChannelContent();
                int keyframeNum = soundEffectKeyframes.getKeyframes().size();
                soundChannel.content.keyframeTimeS = new double[keyframeNum];
                soundChannel.content.keyframeSoundName = new ResourceLocation[keyframeNum];
                int i = 0;
                for (Map.Entry entry : soundEffectKeyframes.getKeyframes().double2ObjectEntrySet()) {
                    soundChannel.content.keyframeTimeS[i] = (Double)entry.getKey();
                    soundChannel.content.keyframeSoundName[i] = (ResourceLocation)entry.getValue();
                    ++i;
                }
                animation.setSoundChannel(soundChannel);
            }
            result.add(animation);
        }
        return result;
    }

    private static void writeBedrockTranslation(ObjectAnimationChannel animationChannel, AnimationKeyframes keyframes) {
        Double2ObjectRBTreeMap<AnimationKeyframes.Keyframe> keyframesMap = keyframes.getKeyframes();
        animationChannel.content.keyframeTimeS = new float[keyframesMap.size()];
        animationChannel.content.values = new float[keyframesMap.size()][];
        animationChannel.content.lerpModes = new AnimationChannelContent.LerpMode[keyframesMap.size()];
        int index = 0;
        Vector3f pre = null;
        for (Double2ObjectMap.Entry entry : keyframesMap.double2ObjectEntrySet()) {
            animationChannel.content.keyframeTimeS[index] = (float)entry.getDoubleKey();
            AnimationKeyframes.Keyframe keyframe = (AnimationKeyframes.Keyframe)entry.getValue();
            if (keyframe.pre() != null || keyframe.post() != null) {
                if (keyframe.pre() != null && keyframe.post() != null) {
                    animationChannel.content.values[index] = new float[6];
                    pre = new Vector3f((Vector3fc)keyframe.pre());
                    Vector3f post = new Vector3f((Vector3fc)keyframe.post());
                    pre.mul(0.0625f, 0.0625f, 0.0625f);
                    post.mul(0.0625f, 0.0625f, 0.0625f);
                    Animations.readVector3fToArray(animationChannel.content.values[index], pre, 0);
                    Animations.readVector3fToArray(animationChannel.content.values[index], post, 3);
                } else if (keyframe.pre() != null) {
                    animationChannel.content.values[index] = new float[3];
                    pre = new Vector3f((Vector3fc)keyframe.pre());
                    pre.mul(0.0625f, 0.0625f, 0.0625f);
                    Animations.readVector3fToArray(animationChannel.content.values[index], pre, 0);
                } else {
                    animationChannel.content.values[index] = new float[3];
                    Vector3f post = new Vector3f((Vector3fc)keyframe.post());
                    post.mul(0.0625f, 0.0625f, 0.0625f);
                    Animations.readVector3fToArray(animationChannel.content.values[index], post, 0);
                }
            } else if (keyframe.data() != null) {
                animationChannel.content.values[index] = new float[3];
                Vector3f data = new Vector3f((Vector3fc)keyframe.data());
                data.mul(0.0625f, 0.0625f, 0.0625f);
                Animations.readVector3fToArray(animationChannel.content.values[index], data, 0);
            }
            String lerpModeName = keyframe.lerpMode();
            if (lerpModeName != null) {
                try {
                    animationChannel.content.lerpModes[index] = AnimationChannelContent.LerpMode.valueOf(lerpModeName.toUpperCase(Locale.ENGLISH));
                }
                catch (IllegalArgumentException e) {
                    animationChannel.content.lerpModes[index] = AnimationChannelContent.LerpMode.LINEAR;
                }
            } else {
                animationChannel.content.lerpModes[index] = AnimationChannelContent.LerpMode.LINEAR;
            }
            ++index;
        }
    }

    private static void writeBedrockRotation(ObjectAnimationChannel animationChannel, AnimationKeyframes keyframes) {
        Double2ObjectRBTreeMap<AnimationKeyframes.Keyframe> keyframesMap = keyframes.getKeyframes();
        animationChannel.content.keyframeTimeS = new float[keyframesMap.size()];
        animationChannel.content.values = new float[keyframesMap.size()][];
        animationChannel.content.lerpModes = new AnimationChannelContent.LerpMode[keyframesMap.size()];
        int index = 0;
        Vector3f pre = null;
        for (Double2ObjectMap.Entry entry : keyframesMap.double2ObjectEntrySet()) {
            animationChannel.content.keyframeTimeS[index] = (float)entry.getDoubleKey();
            AnimationKeyframes.Keyframe keyframe = (AnimationKeyframes.Keyframe)entry.getValue();
            if (keyframe.pre() != null || keyframe.post() != null) {
                if (keyframe.pre() != null && keyframe.post() != null) {
                    animationChannel.content.values[index] = new float[6];
                    pre = new Vector3f((Vector3fc)keyframe.pre());
                    Vector3f post = new Vector3f((Vector3fc)keyframe.post());
                    Animations.toAngle(pre);
                    Animations.toAngle(post);
                    animationChannel.content.values[index][0] = pre.x();
                    animationChannel.content.values[index][1] = pre.y();
                    animationChannel.content.values[index][2] = pre.z();
                    animationChannel.content.values[index][3] = post.x();
                    animationChannel.content.values[index][4] = post.y();
                    animationChannel.content.values[index][5] = post.z();
                } else if (keyframe.pre() != null) {
                    animationChannel.content.values[index] = new float[3];
                    pre = new Vector3f((Vector3fc)keyframe.pre());
                    Animations.toAngle(pre);
                    animationChannel.content.values[index][0] = pre.x();
                    animationChannel.content.values[index][1] = pre.y();
                    animationChannel.content.values[index][2] = pre.z();
                } else {
                    animationChannel.content.values[index] = new float[3];
                    Vector3f post = new Vector3f((Vector3fc)keyframe.post());
                    Animations.toAngle(post);
                    animationChannel.content.values[index][0] = post.x();
                    animationChannel.content.values[index][1] = post.y();
                    animationChannel.content.values[index][2] = post.z();
                }
            } else if (keyframe.data() != null) {
                animationChannel.content.values[index] = new float[3];
                Vector3f data = new Vector3f((Vector3fc)keyframe.data());
                Animations.toAngle(data);
                animationChannel.content.values[index][0] = data.x();
                animationChannel.content.values[index][1] = data.y();
                animationChannel.content.values[index][2] = data.z();
            }
            String lerpModeName = keyframe.lerpMode();
            animationChannel.content.lerpModes[index] = lerpModeName != null ? (lerpModeName.equals(AnimationChannelContent.LerpMode.CATMULLROM.name().toLowerCase()) ? AnimationChannelContent.LerpMode.CATMULLROM : AnimationChannelContent.LerpMode.LINEAR) : AnimationChannelContent.LerpMode.LINEAR;
            ++index;
        }
    }

    private static void writeBedrockScale(ObjectAnimationChannel animationChannel, AnimationKeyframes keyframes) {
        Double2ObjectRBTreeMap<AnimationKeyframes.Keyframe> keyframesMap = keyframes.getKeyframes();
        animationChannel.content.keyframeTimeS = new float[keyframesMap.size()];
        animationChannel.content.values = new float[keyframesMap.size()][];
        animationChannel.content.lerpModes = new AnimationChannelContent.LerpMode[keyframesMap.size()];
        int index = 0;
        Vector3f pre = null;
        for (Double2ObjectMap.Entry entry : keyframesMap.double2ObjectEntrySet()) {
            animationChannel.content.keyframeTimeS[index] = (float)entry.getDoubleKey();
            AnimationKeyframes.Keyframe keyframe = (AnimationKeyframes.Keyframe)entry.getValue();
            if (keyframe.pre() != null || keyframe.post() != null) {
                if (keyframe.pre() != null && keyframe.post() != null) {
                    animationChannel.content.values[index] = new float[6];
                    pre = keyframe.pre();
                    Vector3f post = keyframe.post();
                    Animations.readVector3fToArray(animationChannel.content.values[index], pre, 0);
                    Animations.readVector3fToArray(animationChannel.content.values[index], post, 3);
                } else if (keyframe.pre() != null) {
                    animationChannel.content.values[index] = new float[3];
                    pre = keyframe.pre();
                    Animations.readVector3fToArray(animationChannel.content.values[index], pre, 0);
                } else {
                    animationChannel.content.values[index] = new float[3];
                    Vector3f post = keyframe.post();
                    Animations.readVector3fToArray(animationChannel.content.values[index], post, 0);
                }
            } else if (keyframe.data() != null) {
                animationChannel.content.values[index] = new float[3];
                Vector3f data = keyframe.data();
                Animations.readVector3fToArray(animationChannel.content.values[index], data, 0);
            }
            String lerpModeName = keyframe.lerpMode();
            if (lerpModeName != null) {
                try {
                    animationChannel.content.lerpModes[index] = AnimationChannelContent.LerpMode.valueOf(lerpModeName.toUpperCase(Locale.ENGLISH));
                }
                catch (IllegalArgumentException e) {
                    animationChannel.content.lerpModes[index] = AnimationChannelContent.LerpMode.LINEAR;
                }
            } else {
                animationChannel.content.lerpModes[index] = AnimationChannelContent.LerpMode.LINEAR;
            }
            ++index;
        }
    }

    private static void toAngle(Vector3f vector3f) {
        vector3f.set((float)Math.toRadians(vector3f.x()), (float)Math.toRadians(vector3f.y()), (float)Math.toRadians(vector3f.z()));
    }

    private static void readVector3fToArray(float[] array, Vector3f vector3f, int offset) {
        array[offset] = vector3f.x();
        array[offset + 1] = vector3f.y();
        array[offset + 2] = vector3f.z();
    }
}

