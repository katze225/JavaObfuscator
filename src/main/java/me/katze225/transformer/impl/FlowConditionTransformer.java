package me.katze225.transformer.impl;

import me.katze225.transformer.ITransformer;
import me.katze225.utility.BytecodeUtility;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.util.ArrayList;
import java.util.List;

public class FlowConditionTransformer implements ITransformer {
    private static final int LARGE_METHOD_LIMIT = 1200;
    private static final int MAX_BRIDGES_PER_METHOD = 12;

    @Override
    public void modify(ClassNode classNode) {
        if ((classNode.access & ACC_INTERFACE) != 0) {
            return;
        }

        for (MethodNode method : classNode.methods) {
            if (!isEligible(method)) {
                continue;
            }

            Frame<BasicValue>[] frames;
            try {
                frames = new Analyzer<>(new BasicInterpreter()).analyze(classNode.name, method);
            } catch (AnalyzerException exception) {
                continue;
            }

            AbstractInsnNode[] snapshot = method.instructions.toArray();
            List<BridgeData> bridges = new ArrayList<>();
            int bridgesBudget = Math.min(MAX_BRIDGES_PER_METHOD, Math.max(2, method.instructions.size() / 120));

            for (int index = 0; index < snapshot.length; index++) {
                AbstractInsnNode node = snapshot[index];
                if (bridges.size() >= bridgesBudget) {
                    break;
                }
                if (!(node instanceof JumpInsnNode jumpInsnNode)) {
                    continue;
                }

                if (!isConditionalJump(jumpInsnNode.getOpcode())) {
                    continue;
                }
                if (!hasEmptyStackAfterJump(frames[index], jumpInsnNode.getOpcode())) {
                    continue;
                }

                LabelNode originalTarget = jumpInsnNode.label;
                LabelNode bridgeLabel = new LabelNode();
                LabelNode falseLabel = new LabelNode();

                jumpInsnNode.setOpcode(invertConditionalOpcode(jumpInsnNode.getOpcode()));
                jumpInsnNode.label = falseLabel;

                InsnList reroute = new InsnList();
                reroute.add(new JumpInsnNode(GOTO, bridgeLabel));
                reroute.add(falseLabel);
                method.instructions.insert(jumpInsnNode, reroute);

                bridges.add(new BridgeData(bridgeLabel, originalTarget));
            }

            if (bridges.isEmpty()) {
                continue;
            }

            LabelNode sharedExceptionLabel = new LabelNode();
            InsnList append = new InsnList();

            for (BridgeData bridgeData : bridges) {
                append.add(createBridgeBlock(bridgeData.bridgeLabel, bridgeData.targetLabel, sharedExceptionLabel));
            }

            append.add(sharedExceptionLabel);
            append.add(new TypeInsnNode(NEW, "java/lang/IllegalStateException"));
            append.add(new InsnNode(DUP));
            append.add(new LdcInsnNode("Flow guard"));
            append.add(new MethodInsnNode(INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false));
            append.add(new InsnNode(ATHROW));

            method.instructions.add(append);
        }
    }

    private InsnList createBridgeBlock(LabelNode bridge, LabelNode target, LabelNode exceptionLabel) {
        InsnList list = new InsnList();
        LabelNode fakeLabel = new LabelNode();
        LabelNode nestedPass = new LabelNode();

        list.add(bridge);
        list.add(buildOpaqueSquarePredicate());
        list.add(new JumpInsnNode(IFLT, fakeLabel));

        int first = RANDOM.nextInt();
        int second = RANDOM.nextInt();
        int encoded = first ^ second;
        list.add(BytecodeUtility.newIntegerNode(encoded));
        list.add(BytecodeUtility.newIntegerNode(second));
        list.add(new InsnNode(IXOR));
        list.add(BytecodeUtility.newIntegerNode(first));
        list.add(new JumpInsnNode(IF_ICMPNE, fakeLabel));

        if (RANDOM.nextBoolean()) {
            int k = RANDOM.nextInt(1000) + 50;
            list.add(BytecodeUtility.newIntegerNode(k));
            list.add(BytecodeUtility.newIntegerNode(k));
            list.add(new JumpInsnNode(IF_ICMPEQ, nestedPass));
            list.add(new JumpInsnNode(GOTO, fakeLabel));
            list.add(nestedPass);
        }

        list.add(new JumpInsnNode(GOTO, target));
        list.add(fakeLabel);
        list.add(new JumpInsnNode(GOTO, exceptionLabel));
        return list;
    }

    private InsnList buildOpaqueSquarePredicate() {
        InsnList list = new InsnList();
        int value = RANDOM.nextInt(400) + 100;
        int mask = RANDOM.nextInt();
        int encoded = value ^ mask;
        list.add(BytecodeUtility.newIntegerNode(encoded));
        list.add(BytecodeUtility.newIntegerNode(mask));
        list.add(new InsnNode(IXOR));
        list.add(new InsnNode(DUP));
        list.add(new InsnNode(IMUL));
        return list;
    }

    private boolean hasEmptyStackAfterJump(Frame<BasicValue> frame, int opcode) {
        if (frame == null) {
            return false;
        }
        return frame.getStackSize() == stackOperandsForJump(opcode);
    }

    private int stackOperandsForJump(int opcode) {
        return switch (opcode) {
            case IF_ICMPEQ, IF_ICMPNE, IF_ICMPLT, IF_ICMPGE, IF_ICMPGT, IF_ICMPLE, IF_ACMPEQ, IF_ACMPNE -> 2;
            default -> 1;
        };
    }

    private boolean isEligible(MethodNode method) {
        if (method == null || method.instructions == null || method.instructions.size() == 0) {
            return false;
        }
        if ((method.access & (ACC_ABSTRACT | ACC_NATIVE)) != 0) {
            return false;
        }
        if ("<init>".equals(method.name) || "<clinit>".equals(method.name)) {
            return false;
        }
        if (method.tryCatchBlocks != null && !method.tryCatchBlocks.isEmpty()) {
            return false;
        }
        for (AbstractInsnNode node : method.instructions.toArray()) {
            int op = node.getOpcode();
            if (op == JSR
                    || op == RET
                    || op == TABLESWITCH
                    || op == LOOKUPSWITCH
                    || op == NEW
                    || op == NEWARRAY
                    || op == ANEWARRAY
                    || op == MULTIANEWARRAY
                    || op == INVOKEDYNAMIC
                    || op == MONITORENTER
                    || op == MONITOREXIT) {
                return false;
            }
            if (node instanceof MethodInsnNode methodInsnNode && "<init>".equals(methodInsnNode.name)) {
                return false;
            }
        }
        return method.instructions.size() <= LARGE_METHOD_LIMIT;
    }

    private boolean isConditionalJump(int opcode) {
        return opcode == IFEQ
                || opcode == IFNE
                || opcode == IFLT
                || opcode == IFGE
                || opcode == IFGT
                || opcode == IFLE
                || opcode == IF_ICMPEQ
                || opcode == IF_ICMPNE
                || opcode == IF_ICMPLT
                || opcode == IF_ICMPGE
                || opcode == IF_ICMPGT
                || opcode == IF_ICMPLE
                || opcode == IF_ACMPEQ
                || opcode == IF_ACMPNE
                || opcode == IFNULL
                || opcode == IFNONNULL;
    }

    private int invertConditionalOpcode(int opcode) {
        return switch (opcode) {
            case IFEQ -> IFNE;
            case IFNE -> IFEQ;
            case IFLT -> IFGE;
            case IFGE -> IFLT;
            case IFGT -> IFLE;
            case IFLE -> IFGT;
            case IF_ICMPEQ -> IF_ICMPNE;
            case IF_ICMPNE -> IF_ICMPEQ;
            case IF_ICMPLT -> IF_ICMPGE;
            case IF_ICMPGE -> IF_ICMPLT;
            case IF_ICMPGT -> IF_ICMPLE;
            case IF_ICMPLE -> IF_ICMPGT;
            case IF_ACMPEQ -> IF_ACMPNE;
            case IF_ACMPNE -> IF_ACMPEQ;
            case IFNULL -> IFNONNULL;
            case IFNONNULL -> IFNULL;
            default -> opcode;
        };
    }

    private static final class BridgeData {
        private final LabelNode bridgeLabel;
        private final LabelNode targetLabel;

        private BridgeData(LabelNode bridgeLabel, LabelNode targetLabel) {
            this.bridgeLabel = bridgeLabel;
            this.targetLabel = targetLabel;
        }
    }
}
