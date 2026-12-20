package me.katze225.transformer.impl;

import me.katze225.transformer.ITransformer;
import me.katze225.utility.StringUtility;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Redirects every read/write of a class' own (non-final) fields through generated
 * static accessor methods. Field names stay intact, so reflection keeps working.
 */
public class FieldAccessTransformer implements ITransformer {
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

    @Override
    public void modify(ClassNode classNode) {
        if ((classNode.access & ACC_INTERFACE) != 0 || (classNode.access & ACC_ANNOTATION) != 0) {
            return;
        }
        if (classNode.fields == null || classNode.fields.isEmpty()
                || classNode.methods == null || classNode.methods.isEmpty()) {
            return;
        }

        Map<String, FieldNode> candidates = new HashMap<>();
        for (FieldNode field : classNode.fields) {
            if ((field.access & (ACC_FINAL | ACC_SYNTHETIC)) != 0) {
                continue;
            }
            candidates.put(key(field.name, field.desc), field);
        }
        if (candidates.isEmpty()) {
            return;
        }

        Set<String> usedNames = new HashSet<>();
        for (MethodNode method : classNode.methods) {
            usedNames.add(method.name);
        }

        Map<String, AccessorPair> accessors = new HashMap<>();
        boolean changed = false;

        for (MethodNode method : classNode.methods) {
            if (method.instructions == null || method.instructions.size() == 0) {
                continue;
            }
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof FieldInsnNode fieldInsn) || !fieldInsn.owner.equals(classNode.name)) {
                    continue;
                }
                FieldNode field = candidates.get(key(fieldInsn.name, fieldInsn.desc));
                if (field == null) {
                    continue;
                }

                int opcode = fieldInsn.getOpcode();
                boolean isRead = opcode == GETFIELD || opcode == GETSTATIC;
                boolean isWrite = opcode == PUTFIELD || opcode == PUTSTATIC;
                if (!isRead && !isWrite) {
                    continue;
                }

                AccessorPair pair = accessors.computeIfAbsent(
                        key(field.name, field.desc),
                        ignored -> new AccessorPair(field, classNode.name, (field.access & ACC_STATIC) != 0));

                String name;
                String descriptor;
                if (isRead) {
                    if (pair.getter == null) {
                        pair.getter = uniqueName(usedNames);
                    }
                    name = pair.getter;
                    descriptor = pair.getterDesc();
                } else {
                    if (pair.setter == null) {
                        pair.setter = uniqueName(usedNames);
                    }
                    name = pair.setter;
                    descriptor = pair.setterDesc();
                }

                method.instructions.set(insn,
                        new MethodInsnNode(INVOKESTATIC, classNode.name, name, descriptor, false));
                changed = true;
            }
        }

        if (!changed) {
            return;
        }

        for (AccessorPair pair : accessors.values()) {
            if (pair.getter != null) {
                classNode.methods.add(buildGetter(classNode, pair));
            }
            if (pair.setter != null) {
                classNode.methods.add(buildSetter(classNode, pair));
            }
        }
    }

    private String uniqueName(Set<String> usedNames) {
        String name;
        do {
            name = prefix + StringUtility.randomString(nameLength);
        } while (!usedNames.add(name));
        return name;
    }

    private MethodNode buildGetter(ClassNode owner, AccessorPair pair) {
        MethodNode method = new MethodNode(
                ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, pair.getter, pair.getterDesc(), null, null);
        InsnList list = new InsnList();
        if (pair.isStatic) {
            list.add(new FieldInsnNode(GETSTATIC, owner.name, pair.field.name, pair.field.desc));
        } else {
            list.add(new VarInsnNode(ALOAD, 0));
            list.add(new FieldInsnNode(GETFIELD, owner.name, pair.field.name, pair.field.desc));
        }
        list.add(new InsnNode(returnOpcode(pair.field.desc)));
        method.instructions = list;
        method.maxStack = org.objectweb.asm.Type.getType(pair.field.desc).getSize();
        method.maxLocals = pair.isStatic ? 0 : 1;
        return method;
    }

    private MethodNode buildSetter(ClassNode owner, AccessorPair pair) {
        MethodNode method = new MethodNode(
                ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, pair.setter, pair.setterDesc(), null, null);
        InsnList list = new InsnList();
        if (pair.isStatic) {
            list.add(load(pair.field.desc, 0));
            list.add(new FieldInsnNode(PUTSTATIC, owner.name, pair.field.name, pair.field.desc));
        } else {
            list.add(new VarInsnNode(ALOAD, 0));
            list.add(load(pair.field.desc, 1));
            list.add(new FieldInsnNode(PUTFIELD, owner.name, pair.field.name, pair.field.desc));
        }
        list.add(new InsnNode(RETURN));
        method.instructions = list;
        int valueSize = org.objectweb.asm.Type.getType(pair.field.desc).getSize();
        method.maxStack = valueSize + (pair.isStatic ? 0 : 1);
        method.maxLocals = valueSize + (pair.isStatic ? 0 : 1);
        return method;
    }

    private static AbstractInsnNode load(String descriptor, int slot) {
        switch (descriptor.charAt(0)) {
            case 'J':
                return new VarInsnNode(LLOAD, slot);
            case 'F':
                return new VarInsnNode(FLOAD, slot);
            case 'D':
                return new VarInsnNode(DLOAD, slot);
            case 'L':
            case '[':
                return new VarInsnNode(ALOAD, slot);
            default:
                return new VarInsnNode(ILOAD, slot);
        }
    }

    private static int returnOpcode(String descriptor) {
        switch (descriptor.charAt(0)) {
            case 'J':
                return LRETURN;
            case 'F':
                return FRETURN;
            case 'D':
                return DRETURN;
            case 'L':
            case '[':
                return ARETURN;
            default:
                return IRETURN;
        }
    }

    private static String key(String name, String descriptor) {
        return name + descriptor;
    }

    private static final class AccessorPair {
        private final FieldNode field;
        private final String owner;
        private final boolean isStatic;
        private String getter;
        private String setter;

        private AccessorPair(FieldNode field, String owner, boolean isStatic) {
            this.field = field;
            this.owner = owner;
            this.isStatic = isStatic;
        }

        private String getterDesc() {
            return "(" + (isStatic ? "" : "L" + owner + ";") + ")" + field.desc;
        }

        private String setterDesc() {
            return "(" + (isStatic ? "" : "L" + owner + ";") + field.desc + ")V";
        }
    }
}
