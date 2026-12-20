package me.katze225.transformer.impl;

import me.katze225.transformer.ITransformer;
import me.katze225.utility.BytecodeUtility;
import me.katze225.utility.StringUtility;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class DispatcherTransformer implements ITransformer {
    private static final int LARGE_METHOD_LIMIT = 4000;

    private String prefix;
    private int nameLength = 24;

    @Override
    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    @Override
    public void setNameLength(int nameLength) {
        this.nameLength = nameLength;
    }

    private static boolean isMethodTooLarge(MethodNode method) {
        return method != null && method.instructions != null && method.instructions.size() > LARGE_METHOD_LIMIT;
    }

    @Override
    public void modify(ClassNode classNode) {
        if (classNode == null || classNode.methods == null || classNode.methods.isEmpty()) {
            return;
        }
        if ((classNode.access & ACC_INTERFACE) != 0) {
            return;
        }

        Set<String> used = new HashSet<>();
        for (MethodNode method : classNode.methods) {
            used.add(methodKey(method.name, method.desc));
        }

        Set<Integer> usedKeys = new HashSet<>();
        Map<DispatchGroupKey, DispatchGroup> groups = new LinkedHashMap<>();
        List<MethodNode> snapshot = new ArrayList<>(classNode.methods);

        for (MethodNode method : snapshot) {
            if (!isEligible(method)) {
                continue;
            }

            boolean isStatic = (method.access & ACC_STATIC) != 0;
            Type returnType = Type.getReturnType(method.desc);
            Type[] argTypes = Type.getArgumentTypes(method.desc);
            boolean inline = canInline(method, argTypes, returnType);

            DispatchGroupKey groupKey = new DispatchGroupKey(isStatic, method.desc);
            DispatchGroup group = groups.computeIfAbsent(groupKey, key -> createDispatchGroup(used, key));
            int methodKey = nextUniqueKey(usedKeys);

            String implName = null;
            InsnList inlineInstructions = null;
            if (inline) {
                inlineInstructions = method.instructions;
            } else {
                implName = nextUniqueName(used, method.desc);
                used.add(methodKey(implName, method.desc));

                MethodNode impl = new MethodNode();
                impl.access = toImplAccess(method.access);
                impl.name = implName;
                impl.desc = method.desc;
                impl.signature = method.signature;
                impl.exceptions = method.exceptions;
                impl.instructions = method.instructions;
                impl.tryCatchBlocks = method.tryCatchBlocks;
                impl.localVariables = method.localVariables;
                impl.visibleLocalVariableAnnotations = method.visibleLocalVariableAnnotations;
                impl.invisibleLocalVariableAnnotations = method.invisibleLocalVariableAnnotations;
                impl.maxLocals = method.maxLocals;
                impl.maxStack = method.maxStack;
                classNode.methods.add(impl);
            }

            resetMethodToStub(method);
            buildStub(method, classNode.name, group, methodKey, argTypes, returnType);
            group.entries.add(new DispatchEntry(methodKey, implName, returnType, argTypes, inline, inlineInstructions));
        }

        for (DispatchGroup group : groups.values()) {
            if (!group.entries.isEmpty()) {
                classNode.methods.add(createDispatch(classNode.name, group));
            }
        }
    }

    private static boolean isEligible(MethodNode method) {
        if (method == null) {
            return false;
        }
        if ((method.access & (ACC_ABSTRACT | ACC_NATIVE | ACC_BRIDGE | ACC_SYNTHETIC)) != 0) {
            return false;
        }
        if (method.name.startsWith("<")) {
            return false;
        }
        if (method.instructions == null || method.instructions.size() == 0) {
            return false;
        }
        return !isMethodTooLarge(method);
    }

    private static boolean canInline(MethodNode method, Type[] argTypes, Type returnType) {
        if (argTypes.length != 0 || returnType.getSort() != Type.VOID) {
            return false;
        }
        if (method.tryCatchBlocks != null && !method.tryCatchBlocks.isEmpty()) {
            return false;
        }

        for (AbstractInsnNode instruction : method.instructions) {
            int opcode = instruction.getOpcode();
            if (opcode >= IRETURN && opcode <= RETURN && opcode != RETURN) {
                return false;
            }
        }
        return true;
    }

    private DispatchGroup createDispatchGroup(Set<String> used, DispatchGroupKey key) {
        String dispatchDesc = buildDispatchDescriptor(key.desc);
        String name = nextUniqueName(used, dispatchDesc);
        used.add(methodKey(name, dispatchDesc));

        int decodeXor = RANDOM.nextInt();
        int decodeAdd = RANDOM.nextInt();
        int decodeRotate = 1 + RANDOM.nextInt(31);
        int stateXor = RANDOM.nextInt();
        int stateAdd = RANDOM.nextInt();
        int stateRotate = 1 + RANDOM.nextInt(31);

        return new DispatchGroup(
                key.isStatic,
                key.desc,
                dispatchDesc,
                name,
                decodeXor,
                decodeAdd,
                decodeRotate,
                stateXor,
                stateAdd,
                stateRotate,
                new ArrayList<>()
        );
    }

    private static String buildDispatchDescriptor(String methodDesc) {
        Type methodType = Type.getMethodType(methodDesc);
        Type[] originalArgs = methodType.getArgumentTypes();
        Type[] dispatchArgs = new Type[originalArgs.length + 2];
        dispatchArgs[0] = Type.INT_TYPE;
        dispatchArgs[1] = Type.INT_TYPE;
        System.arraycopy(originalArgs, 0, dispatchArgs, 2, originalArgs.length);
        return Type.getMethodDescriptor(methodType.getReturnType(), dispatchArgs);
    }

    private static void resetMethodToStub(MethodNode method) {
        method.instructions = new InsnList();
        method.tryCatchBlocks = new ArrayList<>();
        method.localVariables = null;
        method.visibleLocalVariableAnnotations = null;
        method.invisibleLocalVariableAnnotations = null;
        method.maxLocals = 0;
        method.maxStack = 0;
    }

    private static void buildStub(MethodNode method,
                                  String owner,
                                  DispatchGroup group,
                                  int key,
                                  Type[] argTypes,
                                  Type returnType) {
        InsnList instructions = method.instructions;
        int mask = RANDOM.nextInt();
        int token = encodeKey(key, mask, group);

        if (!group.isStatic) {
            instructions.add(new VarInsnNode(ALOAD, 0));
        }
        instructions.add(BytecodeUtility.newIntegerNode(token));
        instructions.add(BytecodeUtility.newIntegerNode(mask));

        int varIndex = group.isStatic ? 0 : 1;
        for (Type argType : argTypes) {
            instructions.add(new VarInsnNode(argType.getOpcode(ILOAD), varIndex));
            varIndex += argType.getSize();
        }

        instructions.add(new MethodInsnNode(group.isStatic ? INVOKESTATIC : INVOKESPECIAL,
                owner,
                group.name,
                group.dispatchDesc,
                false));
        instructions.add(new InsnNode(returnType.getOpcode(IRETURN)));
    }

    private static MethodNode createDispatch(String owner, DispatchGroup group) {
        int access = ACC_PRIVATE | ACC_SYNTHETIC | (group.isStatic ? ACC_STATIC : 0);
        MethodNode method = new MethodNode(access, group.name, group.dispatchDesc, null, null);
        InsnList instructions = method.instructions;

        int keyIndex = group.isStatic ? 0 : 1;
        int maskIndex = group.isStatic ? 1 : 2;
        int argsIndex = group.isStatic ? 2 : 3;
        int firstLocal = firstFreeLocal(group.isStatic, group.argTypes);
        int decodedKeyVar = firstLocal;
        int stateVar = firstLocal + 1;
        int bucketVar = firstLocal + 2;
        int inlineLocalBase = firstLocal + 3;
        int bucketMask = group.entries.size() > 6 ? 7 : 3;

        instructions.add(new VarInsnNode(ILOAD, keyIndex));
        instructions.add(new VarInsnNode(ILOAD, maskIndex));
        instructions.add(new InsnNode(IXOR));
        instructions.add(BytecodeUtility.newIntegerNode(group.decodeXor));
        instructions.add(new InsnNode(IXOR));
        instructions.add(BytecodeUtility.newIntegerNode(group.decodeRotate));
        instructions.add(new MethodInsnNode(INVOKESTATIC, "java/lang/Integer", "rotateLeft", "(II)I", false));
        instructions.add(BytecodeUtility.newIntegerNode(group.decodeAdd));
        instructions.add(new InsnNode(IADD));
        instructions.add(new VarInsnNode(ISTORE, decodedKeyVar));

        instructions.add(new VarInsnNode(ILOAD, decodedKeyVar));
        instructions.add(BytecodeUtility.newIntegerNode(group.stateXor));
        instructions.add(new InsnNode(IXOR));
        instructions.add(BytecodeUtility.newIntegerNode(group.stateRotate));
        instructions.add(new MethodInsnNode(INVOKESTATIC, "java/lang/Integer", "rotateRight", "(II)I", false));
        instructions.add(BytecodeUtility.newIntegerNode(group.stateAdd));
        instructions.add(new InsnNode(IADD));
        instructions.add(new VarInsnNode(ISTORE, stateVar));

        instructions.add(new VarInsnNode(ILOAD, stateVar));
        instructions.add(new VarInsnNode(ILOAD, stateVar));
        instructions.add(new IntInsnNode(BIPUSH, 16));
        instructions.add(new InsnNode(IUSHR));
        instructions.add(new InsnNode(IXOR));
        instructions.add(BytecodeUtility.newIntegerNode(bucketMask));
        instructions.add(new InsnNode(IAND));
        instructions.add(new VarInsnNode(ISTORE, bucketVar));

        LabelNode defaultLabel = new LabelNode();
        LabelNode[] bucketLabels = new LabelNode[bucketMask + 1];
        for (int i = 0; i <= bucketMask; i++) {
            bucketLabels[i] = new LabelNode();
        }

        instructions.add(new VarInsnNode(ILOAD, bucketVar));
        instructions.add(new TableSwitchInsnNode(0, bucketMask, defaultLabel, bucketLabels));

        List<List<DispatchEntry>> bucketEntries = bucketizeEntries(group.entries, group, bucketMask);
        for (int bucket = 0; bucket <= bucketMask; bucket++) {
            instructions.add(bucketLabels[bucket]);

            List<DispatchEntry> entries = bucketEntries.get(bucket);
            for (DispatchEntry entry : entries) {
                LabelNode nextCheck = new LabelNode();
                instructions.add(new VarInsnNode(ILOAD, stateVar));
                instructions.add(BytecodeUtility.newIntegerNode(entry.state));
                instructions.add(new JumpInsnNode(IF_ICMPNE, nextCheck));
                if (entry.inline) {
                    instructions.add(buildInlineBody(entry, group, inlineLocalBase));
                } else {
                    instructions.add(buildImplCall(owner, group, entry, argsIndex));
                }
                instructions.add(nextCheck);
            }

            instructions.add(new JumpInsnNode(GOTO, defaultLabel));
        }

        instructions.add(defaultLabel);
        instructions.add(new TypeInsnNode(NEW, "java/lang/IllegalStateException"));
        instructions.add(new InsnNode(DUP));
        instructions.add(new MethodInsnNode(INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "()V", false));
        instructions.add(new InsnNode(ATHROW));
        return method;
    }

    private static List<List<DispatchEntry>> bucketizeEntries(List<DispatchEntry> entries,
                                                              DispatchGroup group,
                                                              int bucketMask) {
        List<List<DispatchEntry>> buckets = new ArrayList<>(bucketMask + 1);
        for (int i = 0; i <= bucketMask; i++) {
            buckets.add(new ArrayList<>());
        }

        for (DispatchEntry entry : entries) {
            entry.state = transformState(entry.key, group);
            int bucket = (entry.state ^ (entry.state >>> 16)) & bucketMask;
            buckets.get(bucket).add(entry);
        }
        return buckets;
    }

    private static InsnList buildImplCall(String owner, DispatchGroup group, DispatchEntry entry, int argsIndex) {
        InsnList instructions = new InsnList();
        if (!group.isStatic) {
            instructions.add(new VarInsnNode(ALOAD, 0));
        }

        int varIndex = argsIndex;
        for (Type argType : entry.argTypes) {
            instructions.add(new VarInsnNode(argType.getOpcode(ILOAD), varIndex));
            varIndex += argType.getSize();
        }

        instructions.add(new MethodInsnNode(group.isStatic ? INVOKESTATIC : INVOKESPECIAL,
                owner,
                entry.implName,
                group.originalDesc,
                false));
        instructions.add(new InsnNode(entry.returnType.getOpcode(IRETURN)));
        return instructions;
    }

    private static InsnList buildInlineBody(DispatchEntry entry, DispatchGroup group, int inlineLocalBase) {
        InsnList cloned = cloneInsnList(entry.inlineInstructions);
        remapInlineLocals(cloned, group.isStatic, inlineLocalBase);

        LabelNode exitLabel = new LabelNode();
        AbstractInsnNode[] nodes = cloned.toArray();
        for (AbstractInsnNode node : nodes) {
            if (node.getOpcode() == RETURN) {
                cloned.insertBefore(node, new JumpInsnNode(GOTO, exitLabel));
                cloned.remove(node);
            }
        }

        cloned.add(exitLabel);
        cloned.add(new InsnNode(RETURN));
        return cloned;
    }

    private static void remapInlineLocals(InsnList instructions, boolean isStatic, int inlineLocalBase) {
        int shiftBase = isStatic ? 0 : 1;
        int shift = inlineLocalBase - shiftBase;

        for (AbstractInsnNode node : instructions.toArray()) {
            if (node instanceof VarInsnNode varInsn) {
                if (!isStatic && varInsn.var == 0) {
                    continue;
                }
                if (varInsn.var >= shiftBase) {
                    varInsn.var += shift;
                }
            } else if (node instanceof IincInsnNode iincInsn) {
                if (!isStatic && iincInsn.var == 0) {
                    continue;
                }
                if (iincInsn.var >= shiftBase) {
                    iincInsn.var += shift;
                }
            }
        }
    }

    private static int firstFreeLocal(boolean isStatic, Type[] argTypes) {
        int index = isStatic ? 0 : 1;
        index += 2;
        for (Type argType : argTypes) {
            index += argType.getSize();
        }
        return index;
    }

    private static int encodeKey(int key, int mask, DispatchGroup group) {
        return Integer.rotateRight(key - group.decodeAdd, group.decodeRotate) ^ mask ^ group.decodeXor;
    }

    private static int transformState(int key, DispatchGroup group) {
        return Integer.rotateRight(key ^ group.stateXor, group.stateRotate) + group.stateAdd;
    }

    private int toImplAccess(int original) {
        int flags = original & (ACC_STATIC | ACC_BRIDGE | ACC_VARARGS | ACC_STRICT | ACC_FINAL);
        return flags | ACC_PRIVATE | ACC_SYNTHETIC;
    }

    private String nextUniqueName(Set<String> used, String desc) {
        String name;
        do {
            name = prefix + StringUtility.randomString(nameLength);
        } while (used.contains(methodKey(name, desc)));
        return name;
    }

    private static String methodKey(String name, String desc) {
        return name + '|' + desc;
    }

    private static int nextUniqueKey(Set<Integer> used) {
        int key;
        do {
            key = RANDOM.nextInt();
        } while (!used.add(key));
        return key;
    }

    private static InsnList cloneInsnList(InsnList original) {
        InsnList clone = new InsnList();
        Map<LabelNode, LabelNode> labelMap = new HashMap<>();

        for (AbstractInsnNode node : original) {
            if (node instanceof LabelNode labelNode) {
                labelMap.put(labelNode, new LabelNode());
            }
        }

        for (AbstractInsnNode node : original) {
            clone.add(node.clone(labelMap));
        }
        return clone;
    }

    private static final class DispatchGroupKey {
        private final boolean isStatic;
        private final String desc;

        private DispatchGroupKey(boolean isStatic, String desc) {
            this.isStatic = isStatic;
            this.desc = desc;
        }

        @Override
        public boolean equals(Object object) {
            if (this == object) {
                return true;
            }
            if (!(object instanceof DispatchGroupKey that)) {
                return false;
            }
            return isStatic == that.isStatic && Objects.equals(desc, that.desc);
        }

        @Override
        public int hashCode() {
            return Objects.hash(isStatic, desc);
        }
    }

    private static final class DispatchGroup {
        private final boolean isStatic;
        private final String originalDesc;
        private final String dispatchDesc;
        private final String name;
        private final int decodeXor;
        private final int decodeAdd;
        private final int decodeRotate;
        private final int stateXor;
        private final int stateAdd;
        private final int stateRotate;
        private final Type[] argTypes;
        private final List<DispatchEntry> entries;

        private DispatchGroup(boolean isStatic,
                              String originalDesc,
                              String dispatchDesc,
                              String name,
                              int decodeXor,
                              int decodeAdd,
                              int decodeRotate,
                              int stateXor,
                              int stateAdd,
                              int stateRotate,
                              List<DispatchEntry> entries) {
            this.isStatic = isStatic;
            this.originalDesc = originalDesc;
            this.dispatchDesc = dispatchDesc;
            this.name = name;
            this.decodeXor = decodeXor;
            this.decodeAdd = decodeAdd;
            this.decodeRotate = decodeRotate;
            this.stateXor = stateXor;
            this.stateAdd = stateAdd;
            this.stateRotate = stateRotate;
            this.argTypes = Type.getArgumentTypes(originalDesc);
            this.entries = entries;
        }
    }

    private static final class DispatchEntry {
        private final int key;
        private final String implName;
        private final Type returnType;
        private final Type[] argTypes;
        private final boolean inline;
        private final InsnList inlineInstructions;
        private int state;

        private DispatchEntry(int key,
                              String implName,
                              Type returnType,
                              Type[] argTypes,
                              boolean inline,
                              InsnList inlineInstructions) {
            this.key = key;
            this.implName = implName;
            this.returnType = returnType;
            this.argTypes = argTypes;
            this.inline = inline;
            this.inlineInstructions = inlineInstructions;
        }
    }
}
