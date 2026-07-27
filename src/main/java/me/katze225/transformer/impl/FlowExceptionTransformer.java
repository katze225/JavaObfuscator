package me.katze225.transformer.impl;

import me.katze225.transformer.ITransformer;
import me.katze225.utility.BytecodeUtility;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.Frame;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class FlowExceptionTransformer implements ITransformer {
    private static final int LARGE_METHOD_LIMIT = 1200;
    private static final int MAX_INSERTIONS_PER_METHOD = 8;

    @Override
    public void modify(ClassNode classNode) {
        if ((classNode.access & ACC_INTERFACE) != 0) {
            return;
        }

        for (MethodNode method : classNode.methods) {
            if (!isEligible(method)) {
                continue;
            }

            AbstractInsnNode[] snapshot = method.instructions.toArray();
            Frame<BasicValue>[] frames;
            try {
                frames = new Analyzer<>(new BasicInterpreter()).analyze(classNode.name, method);
            } catch (AnalyzerException exception) {
                continue;
            }

            int insertionRate = 30 + RANDOM.nextInt(41);
            List<Anchor> anchors = new ArrayList<>();
            int budget = Math.min(MAX_INSERTIONS_PER_METHOD, Math.max(2, method.instructions.size() / 160));

            for (Anchor anchor : collectSafeAnchors(method, snapshot, frames)) {
                if (RANDOM.nextInt(100) >= insertionRate) {
                    continue;
                }
                anchors.add(anchor);
                if (anchors.size() >= budget) {
                    break;
                }
            }

            if (anchors.isEmpty()) {
                continue;
            }

            for (Anchor anchor : anchors) {
                if (anchor.insertAfter) {
                    method.instructions.insert(anchor.node, buildGuardedThrow());
                } else {
                    method.instructions.insertBefore(anchor.node, buildGuardedThrow());
                }
            }
        }
    }

    private List<Anchor> collectSafeAnchors(MethodNode method,
                                            AbstractInsnNode[] snapshot,
                                            Frame<BasicValue>[] frames) {
        List<Anchor> anchors = new ArrayList<>();
        Set<AbstractInsnNode> seenNodes = new LinkedHashSet<>();
        Map<AbstractInsnNode, Integer> indices = new HashMap<>();
        for (int i = 0; i < snapshot.length; i++) {
            indices.put(snapshot[i], i);
        }

        AbstractInsnNode firstInstruction = firstExecutable(method.instructions.getFirst());
        if (firstInstruction != null && hasEmptyInputStack(firstInstruction, indices, frames) && seenNodes.add(firstInstruction)) {
            anchors.add(new Anchor(firstInstruction, false));
        }

        for (AbstractInsnNode node : snapshot) {
            if (!(node instanceof JumpInsnNode jumpInsnNode)) {
                continue;
            }

            AbstractInsnNode jumpTarget = firstExecutable(jumpInsnNode.label);
            if (jumpTarget != null && hasEmptyInputStack(jumpTarget, indices, frames) && seenNodes.add(jumpTarget)) {
                anchors.add(new Anchor(jumpTarget, false));
            }

            AbstractInsnNode fallthrough = firstExecutable(node.getNext());
            if (fallthrough != null
                    && isSafeFallthroughAnchor(node.getOpcode())
                    && hasEmptyInputStack(fallthrough, indices, frames)
                    && seenNodes.add(fallthrough)) {
                anchors.add(new Anchor(fallthrough, false));
            }
        }

        return anchors;
    }

    private boolean hasEmptyInputStack(AbstractInsnNode node,
                                       Map<AbstractInsnNode, Integer> indices,
                                       Frame<BasicValue>[] frames) {
        Integer index = indices.get(node);
        if (index == null) {
            return false;
        }
        Frame<BasicValue> frame = frames[index];
        return frame != null && frame.getStackSize() == 0;
    }

    private AbstractInsnNode firstExecutable(AbstractInsnNode node) {
        AbstractInsnNode current = node;
        while (current != null && (current instanceof LabelNode || current instanceof LineNumberNode || current.getOpcode() < 0)) {
            current = current.getNext();
        }
        return current;
    }

    private boolean isSafeFallthroughAnchor(int opcode) {
        return opcode == GOTO
                || opcode == IFEQ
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

    private InsnList buildGuardedThrow() {
        InsnList list = new InsnList();
        LabelNode continueLabel = new LabelNode();
        LabelNode throwLabel = new LabelNode();
        LabelNode nestedLabel = new LabelNode();

        int a = RANDOM.nextInt(4000) + 500;
        int b = a + 1 + RANDOM.nextInt(100);
        int mask = RANDOM.nextInt();

        list.add(BytecodeUtility.newIntegerNode(a ^ mask));
        list.add(BytecodeUtility.newIntegerNode(mask));
        list.add(new InsnNode(IXOR));
        list.add(new InsnNode(DUP));
        list.add(new InsnNode(IMUL));

        list.add(BytecodeUtility.newIntegerNode(b ^ mask));
        list.add(BytecodeUtility.newIntegerNode(mask));
        list.add(new InsnNode(IXOR));
        list.add(new InsnNode(DUP));
        list.add(new InsnNode(IMUL));
        list.add(new JumpInsnNode(IF_ICMPEQ, nestedLabel));
        list.add(new JumpInsnNode(GOTO, continueLabel));

        list.add(nestedLabel);
        int x = RANDOM.nextInt();
        int y = RANDOM.nextInt();
        list.add(BytecodeUtility.newIntegerNode(x ^ y));
        list.add(BytecodeUtility.newIntegerNode(y));
        list.add(new InsnNode(IXOR));
        list.add(BytecodeUtility.newIntegerNode(x));
        list.add(new JumpInsnNode(IF_ICMPEQ, throwLabel));
        list.add(new JumpInsnNode(GOTO, continueLabel));

        list.add(throwLabel);
        list.add(new TypeInsnNode(NEW, "java/lang/IllegalStateException"));
        list.add(new InsnNode(DUP));
        list.add(new LdcInsnNode("Flow exception"));
        list.add(new MethodInsnNode(INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false));
        list.add(new InsnNode(ATHROW));

        list.add(continueLabel);
        return list;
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

    private static final class Anchor {
        private final AbstractInsnNode node;
        private final boolean insertAfter;

        private Anchor(AbstractInsnNode node, boolean insertAfter) {
            this.node = node;
            this.insertAfter = insertAfter;
        }
    }
}
