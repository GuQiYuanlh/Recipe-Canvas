package dev.recipecanvas.mmcr.design;

import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ContextFactory;
import dev.latvian.mods.rhino.Parser;
import dev.latvian.mods.rhino.ast.*;
import java.util.function.Consumer;

final class MmcrScriptSyntax {
   private MmcrScriptSyntax() {}

   static AstRoot parse(String source) {
      if (source.length() > 1_000_000) throw new IllegalArgumentException("机器 脚本超过 1 MB");
      try {
         return new Parser(new Context(new ContextFactory())).parse(source, "mmcr-workbench", 1);
      } catch (RuntimeException error) {
         throw new IllegalArgumentException("无效的 KubeJS 语法：" + error.getMessage(), error);
      }
   }

   static void walk(AstNode node, Consumer<AstNode> visitor) {
        if (node == null) return;
        visitor.accept(node);
        switch (node) {
            case ExpressionStatement expression -> walk(expression.getExpression(), visitor);
            case ParenthesizedExpression expression -> walk(expression.getExpression(), visitor);
            case ReturnStatement statement -> walk(statement.getReturnValue(), visitor);
            case IfStatement statement -> {
                walk(statement.getCondition(), visitor);
                walk(statement.getThenPart(), visitor);
                walk(statement.getElsePart(), visitor);
            }
            case ConditionalExpression expression -> {
                walk(expression.getTestExpression(), visitor);
                walk(expression.getTrueExpression(), visitor);
                walk(expression.getFalseExpression(), visitor);
            }
            case InfixExpression expression -> {
                walk(expression.getLeft(), visitor);
                walk(expression.getRight(), visitor);
            }
            case FunctionCall call -> {
                walk(call.getTarget(), visitor);
                call.getArguments().forEach(argument -> walk(argument, visitor));
            }
            case FunctionNode function -> walk(function.getBody(), visitor);
            case VariableDeclaration declaration -> declaration.getVariables().forEach(variable -> walk(variable.getInitializer(), visitor));
            case ObjectLiteral object -> object.getElements().forEach(property -> walk(property.getRight(), visitor));
            case ArrayLiteral array -> array.getElements().forEach(element -> walk(element, visitor));
            case Loop loop -> walk(loop.getBody(), visitor);
            case SwitchStatement selection -> selection.getCases().forEach(branch -> walk(branch, visitor));
            case SwitchCase branch -> branch.getStatements().forEach(statement -> walk(statement, visitor));
            case TryStatement attempt -> {
                walk(attempt.getTryBlock(), visitor);
                attempt.getCatchClauses().forEach(handler -> walk(handler.getBody(), visitor));
                walk(attempt.getFinallyBlock(), visitor);
            }
            default -> {
                for (var child : node) if (child instanceof AstNode ast) walk(ast, visitor);
            }
        }
    }

   static boolean argument(String source, boolean callback) {
      if (source.isBlank() || source.length() > 32_768) return false;
      try {
         String prefix = "workbenchArgument(";
         var root = parse(prefix + source + "\n);");
         if (!(root.getFirstChild() instanceof ExpressionStatement statement) || statement.getNext() != null
               || !(statement.getExpression() instanceof FunctionCall call)
               || !(call.getTarget() instanceof Name name) || !name.getIdentifier().equals("workbenchArgument")
               || call.getRp() != prefix.length() + source.length() + 1 || call.getArguments().size() != 1) return false;
         AstNode value = call.getArguments().getFirst();
         while (value instanceof ParenthesizedExpression wrapped) value = wrapped.getExpression();
         return !callback || value instanceof FunctionNode || value instanceof Name || value instanceof PropertyGet;
      } catch (IllegalArgumentException invalid) {
         return false;
      }
   }

   static String lastArgument(String source, FunctionCall call) {
      return source.substring(call.getArguments().getLast().getAbsolutePosition(),
         call.getAbsolutePosition() + call.getRp()).stripTrailing();
   }
}
