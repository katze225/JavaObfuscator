package me.katze225.transformer.impl;

import me.katze225.transformer.ITransformer;
import me.katze225.utility.BytecodeUtility;
import me.katze225.utility.StringUtility;
import org.objectweb.asm.Label;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.GeneratorAdapter;
import org.objectweb.asm.commons.Method;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class StringTransformer implements ITransformer {
    private static final int LARGE_METHOD_LIMIT = 4000;
    private static final int INDEX_MULTIPLIER = 0x45D9F3B;
    private static final Type STRING_TYPE = Type.getType(String.class);
    private static final Type THROWABLE_TYPE = Type.getType(Throwable.class);
    private static final Type STACK_TRACE_ARRAY_TYPE = Type.getType(StackTraceElement[].class);
    private static final Type STACK_TRACE_TYPE = Type.getType(StackTraceElement.class);
    private static final Type CHAR_ARRAY_TYPE = Type.getType(char[].class);
    private static final Method THROWABLE_INIT = new Method("<init>", "()V");
    private static final Method GET_STACK_TRACE = new Method("getStackTrace", "()[Ljava/lang/StackTraceElement;");
    private static final Method GET_CLASS_NAME = new Method("getClassName", "()Ljava/lang/String;");
    private static final Method GET_METHOD_NAME = new Method("getMethodName", "()Ljava/lang/String;");
    private static final Method STRING_HASH_CODE = new Method("hashCode", "()I");
    private static final Method STRING_TO_CHAR_ARRAY = new Method("toCharArray", "()[C");
    private static final Method STRING_INIT_FROM_CHARS = new Method("<init>", "([C)V");
    private static final Method STRING_INTERN = new Method("intern", "()Ljava/lang/String;");
    private static final Method ROTATE_LEFT = new Method("rotateLeft", "(II)I");
    private static final Method ROTATE_RIGHT = new Method("rotateRight", "(II)I");

    private String prefix;

    @Override
    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    private static boolean isMethodTooLarge(MethodNode method) {
        return method != null && method.instructions != null && method.instructions.size() > LARGE_METHOD_LIMIT;
    }

    private static int buildCallerHash(String owner, String methodName) {
        return 31 * owner.replace('/', '.').hashCode() + methodName.hashCode();
    }

    private static int mix(int k1, int k2, int k3, int k4, int callerHash, int index, int length) {
        int value = Integer.rotateLeft(k1, index & 31);
        value ^= Integer.rotateRight(k2, (index * 3 + 1) & 31);
        value += callerHash ^ Integer.rotateLeft(k3, 5);
        value ^= Integer.rotateRight(k4, 3);
        value += length * 17;
        value ^= index * INDEX_MULTIPLIER;
        value ^= value >>> 16;
        return value;
    }

    private static String encrypt(String value, int k1, int k2, int k3, int k4, int callerHash) {
        char[] input = value.toCharArray();
        char[] output = new char[input.length];
        for (int i = 0; i < input.length; i++) {
            output[i] = (char) (input[i] ^ mix(k1, k2, k3, k4, callerHash, i, input.length));
        }
        return new String(output);
    }

    private String nextMethodName(ClassNode node, String descriptor) {
        String name;
        do {
            name = prefix + StringUtility.randomString(24);
        } while (BytecodeUtility.getMethod(node, name, descriptor) != null);
        return name;
    }

    private String buildDescriptor(int dummyBefore, int dummyAfter) {
        StringBuilder builder = new StringBuilder("(");
        for (int i = 0; i < dummyBefore; i++) {
            builder.append('I');
        }
        builder.append("IILjava/lang/String;II");
        for (int i = 0; i < dummyAfter; i++) {
            builder.append('I');
        }
        builder.append(")Ljava/lang/String;");
        return builder.toString();
    }

    private InsnList buildDecryptCall(ClassNode node,
                                      String methodName,
                                      String descriptor,
                                      String original,
                                      int callerHash,
                                      int dummyBefore,
                                      int dummyAfter) {
        int k1 = RANDOM.nextInt();
        int k2 = RANDOM.nextInt();
        int k3 = RANDOM.nextInt();
        int k4 = RANDOM.nextInt();

        InsnList instructions = new InsnList();
        for (int i = 0; i < dummyBefore; i++) {
            instructions.add(BytecodeUtility.newIntegerNode(RANDOM.nextInt()));
        }
        instructions.add(BytecodeUtility.newIntegerNode(k1));
        instructions.add(BytecodeUtility.newIntegerNode(k2));
        instructions.add(new LdcInsnNode(encrypt(original, k1, k2, k3, k4, callerHash)));
        instructions.add(BytecodeUtility.newIntegerNode(k3));
        instructions.add(BytecodeUtility.newIntegerNode(k4));
        for (int i = 0; i < dummyAfter; i++) {
            instructions.add(BytecodeUtility.newIntegerNode(RANDOM.nextInt()));
        }
        instructions.add(new MethodInsnNode(INVOKESTATIC, node.name, methodName, descriptor, false));
        return instructions;
    }

    private void addDecryptMethod(ClassNode node, String methodName, String descriptor, int dummyBefore) {
        MethodNode methodNode = new MethodNode(ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, methodName, descriptor, null, null);
        GeneratorAdapter adapter = new GeneratorAdapter(methodNode, methodNode.access, methodNode.name, methodNode.desc);

        int key1Arg = dummyBefore;
        int key2Arg = dummyBefore + 1;
        int payloadArg = dummyBefore + 2;
        int key3Arg = dummyBefore + 3;
        int key4Arg = dummyBefore + 4;

        int stackVar = adapter.newLocal(STACK_TRACE_ARRAY_TYPE);
        int callerVar = adapter.newLocal(STACK_TRACE_TYPE);
        int callerHashVar = adapter.newLocal(Type.INT_TYPE);
        int inputVar = adapter.newLocal(CHAR_ARRAY_TYPE);
        int outputVar = adapter.newLocal(CHAR_ARRAY_TYPE);
        int indexVar = adapter.newLocal(Type.INT_TYPE);
        int mixVar = adapter.newLocal(Type.INT_TYPE);

        adapter.visitCode();
        adapter.newInstance(THROWABLE_TYPE);
        adapter.dup();
        adapter.invokeConstructor(THROWABLE_TYPE, THROWABLE_INIT);
        adapter.invokeVirtual(THROWABLE_TYPE, GET_STACK_TRACE);
        adapter.storeLocal(stackVar);

        adapter.loadLocal(stackVar);
        adapter.arrayLength();
        Label useFirstElement = adapter.newLabel();
        Label afterCallerLoad = adapter.newLabel();
        adapter.push(1);
        adapter.ifICmp(GeneratorAdapter.LE, useFirstElement);
        adapter.loadLocal(stackVar);
        adapter.push(1);
        adapter.arrayLoad(STACK_TRACE_TYPE);
        adapter.storeLocal(callerVar);
        adapter.goTo(afterCallerLoad);

        adapter.mark(useFirstElement);
        adapter.loadLocal(stackVar);
        adapter.push(0);
        adapter.arrayLoad(STACK_TRACE_TYPE);
        adapter.storeLocal(callerVar);
        adapter.mark(afterCallerLoad);

        adapter.loadLocal(callerVar);
        adapter.invokeVirtual(STACK_TRACE_TYPE, GET_CLASS_NAME);
        adapter.invokeVirtual(STRING_TYPE, STRING_HASH_CODE);
        adapter.push(31);
        adapter.math(GeneratorAdapter.MUL, Type.INT_TYPE);
        adapter.loadLocal(callerVar);
        adapter.invokeVirtual(STACK_TRACE_TYPE, GET_METHOD_NAME);
        adapter.invokeVirtual(STRING_TYPE, STRING_HASH_CODE);
        adapter.math(GeneratorAdapter.ADD, Type.INT_TYPE);
        adapter.storeLocal(callerHashVar);

        adapter.loadArg(payloadArg);
        adapter.invokeVirtual(STRING_TYPE, STRING_TO_CHAR_ARRAY);
        adapter.storeLocal(inputVar);

        adapter.loadLocal(inputVar);
        adapter.arrayLength();
        adapter.newArray(Type.CHAR_TYPE);
        adapter.storeLocal(outputVar);

        adapter.push(0);
        adapter.storeLocal(indexVar);

        Label loopStart = adapter.newLabel();
        Label loopEnd = adapter.newLabel();
        adapter.mark(loopStart);
        adapter.loadLocal(indexVar);
        adapter.loadLocal(inputVar);
        adapter.arrayLength();
        adapter.ifICmp(GeneratorAdapter.GE, loopEnd);

        adapter.loadArg(key1Arg);
        adapter.loadLocal(indexVar);
        adapter.push(31);
        adapter.math(GeneratorAdapter.AND, Type.INT_TYPE);
        adapter.invokeStatic(Type.getType(Integer.class), ROTATE_LEFT);
        adapter.storeLocal(mixVar);

        adapter.loadLocal(mixVar);
        adapter.loadArg(key2Arg);
        adapter.loadLocal(indexVar);
        adapter.push(3);
        adapter.math(GeneratorAdapter.MUL, Type.INT_TYPE);
        adapter.push(1);
        adapter.math(GeneratorAdapter.ADD, Type.INT_TYPE);
        adapter.push(31);
        adapter.math(GeneratorAdapter.AND, Type.INT_TYPE);
        adapter.invokeStatic(Type.getType(Integer.class), ROTATE_RIGHT);
        adapter.math(GeneratorAdapter.XOR, Type.INT_TYPE);
        adapter.storeLocal(mixVar);

        adapter.loadLocal(mixVar);
        adapter.loadLocal(callerHashVar);
        adapter.loadArg(key3Arg);
        adapter.push(5);
        adapter.invokeStatic(Type.getType(Integer.class), ROTATE_LEFT);
        adapter.math(GeneratorAdapter.XOR, Type.INT_TYPE);
        adapter.math(GeneratorAdapter.ADD, Type.INT_TYPE);
        adapter.storeLocal(mixVar);

        adapter.loadLocal(mixVar);
        adapter.loadArg(key4Arg);
        adapter.push(3);
        adapter.invokeStatic(Type.getType(Integer.class), ROTATE_RIGHT);
        adapter.math(GeneratorAdapter.XOR, Type.INT_TYPE);
        adapter.storeLocal(mixVar);

        adapter.loadLocal(mixVar);
        adapter.loadLocal(inputVar);
        adapter.arrayLength();
        adapter.push(17);
        adapter.math(GeneratorAdapter.MUL, Type.INT_TYPE);
        adapter.math(GeneratorAdapter.ADD, Type.INT_TYPE);
        adapter.storeLocal(mixVar);

        adapter.loadLocal(mixVar);
        adapter.loadLocal(indexVar);
        adapter.push(INDEX_MULTIPLIER);
        adapter.math(GeneratorAdapter.MUL, Type.INT_TYPE);
        adapter.math(GeneratorAdapter.XOR, Type.INT_TYPE);
        adapter.storeLocal(mixVar);

        adapter.loadLocal(mixVar);
        adapter.loadLocal(mixVar);
        adapter.push(16);
        adapter.math(GeneratorAdapter.USHR, Type.INT_TYPE);
        adapter.math(GeneratorAdapter.XOR, Type.INT_TYPE);
        adapter.storeLocal(mixVar);

        adapter.loadLocal(outputVar);
        adapter.loadLocal(indexVar);
        adapter.loadLocal(inputVar);
        adapter.loadLocal(indexVar);
        adapter.arrayLoad(Type.CHAR_TYPE);
        adapter.loadLocal(mixVar);
        adapter.math(GeneratorAdapter.XOR, Type.INT_TYPE);
        adapter.visitInsn(I2C);
        adapter.arrayStore(Type.CHAR_TYPE);

        adapter.iinc(indexVar, 1);
        adapter.goTo(loopStart);
        adapter.mark(loopEnd);

        adapter.newInstance(STRING_TYPE);
        adapter.dup();
        adapter.loadLocal(outputVar);
        adapter.invokeConstructor(STRING_TYPE, STRING_INIT_FROM_CHARS);
        adapter.invokeVirtual(STRING_TYPE, STRING_INTERN);
        adapter.returnValue();
        adapter.endMethod();

        node.methods.add(methodNode);
    }

    @Override
    public void modify(ClassNode node) {
        if ((node.access & ACC_INTERFACE) != 0 || node.methods == null || node.methods.isEmpty()) {
            return;
        }

        try {
            Map<String, String> privateStaticStrings = new HashMap<>();
            List<FieldNode> fieldsToRemove = new ArrayList<>();

            for (FieldNode field : node.fields) {
                if ((field.access & ACC_PRIVATE) != 0
                        && (field.access & ACC_STATIC) != 0
                        && "Ljava/lang/String;".equals(field.desc)
                        && field.value instanceof String value) {
                    privateStaticStrings.put(field.name, value);
                    fieldsToRemove.add(field);
                }
            }

            int dummyBefore = RANDOM.nextInt(4);
            int dummyAfter = RANDOM.nextInt(4);
            String descriptor = buildDescriptor(dummyBefore, dummyAfter);
            String decryptMethodName = nextMethodName(node, descriptor);
            boolean used = false;

            for (MethodNode method : node.methods) {
                if (method.name.equals(decryptMethodName) && method.desc.equals(descriptor)) {
                    continue;
                }
                if (method.instructions == null || method.instructions.size() == 0 || isMethodTooLarge(method)) {
                    continue;
                }

                int callerHash = buildCallerHash(node.name, method.name);

                final boolean[] methodUsed = {false};
                BytecodeUtility.forEach(method.instructions, instruction -> {
                    if (instruction instanceof FieldInsnNode fieldInsn
                            && fieldInsn.getOpcode() == GETSTATIC
                            && fieldInsn.owner.equals(node.name)
                            && privateStaticStrings.containsKey(fieldInsn.name)) {
                        InsnList replacement = buildDecryptCall(
                                node,
                                decryptMethodName,
                                descriptor,
                                privateStaticStrings.get(fieldInsn.name),
                                callerHash,
                                dummyBefore,
                                dummyAfter
                        );
                        method.instructions.insert(fieldInsn, replacement);
                        method.instructions.remove(fieldInsn);
                        methodUsed[0] = true;
                    }
                });

                BytecodeUtility.forEach(method.instructions, LdcInsnNode.class, ldc -> {
                    if (ldc.cst instanceof String value) {
                        InsnList replacement = buildDecryptCall(
                                node,
                                decryptMethodName,
                                descriptor,
                                value,
                                callerHash,
                                dummyBefore,
                                dummyAfter
                        );
                        method.instructions.insert(ldc, replacement);
                        method.instructions.remove(ldc);
                        methodUsed[0] = true;
                    }
                });

                used |= methodUsed[0];
            }

            for (FieldNode field : fieldsToRemove) {
                node.fields.remove(field);
            }

            if (!used) {
                return;
            }

            addDecryptMethod(node, decryptMethodName, descriptor, dummyBefore);
        } catch (Exception exception) {
            exception.printStackTrace();
        }
    }
}
