package com.air.nc5dev.codecheck;

import com.air.nc5dev.enums.NcVersionEnum;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.intellij.codeInspection.AbstractBaseJavaLocalInspectionTool;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaElementVisitor;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiImportStatement;
import com.intellij.psi.PsiImportStatementBase;
import com.intellij.psi.PsiImportStaticStatement;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

public class NCDefualtLocalInspectionTool extends AbstractBaseJavaLocalInspectionTool {
    private static final String CLOUD_LOCATOR = "nccloud.framework.service.ServiceLocator";
    private static final String NC_LOCATOR = "nc.bs.framework.common.NCLocator";

    @NotNull
    @Override
    // 通过 Java PSI 在对应 import 行报告 NC 目录规则，编辑时即可看到违规位置。
    // Report NC directory rules on their import statements through Java PSI so violations appear while editing.
    public PsiElementVisitor buildVisitor(@NotNull ProblemsHolder holder, boolean onTheFly) {
        SourceScope from = SourceScope.forFile(holder.getFile().getVirtualFile());
        if (from == null || from == SourceScope.TEST) {
            return PsiElementVisitor.EMPTY_VISITOR;
        }
        return new JavaElementVisitor() {
            @Override
            public void visitImportStatement(PsiImportStatement statement) {
                checkImport(statement, statement.resolve());
            }

            @Override
            public void visitImportStaticStatement(PsiImportStaticStatement statement) {
                checkImport(statement, statement.resolveTargetClass());
            }

            private void checkImport(PsiImportStatementBase statement, PsiElement resolved) {
                PsiJavaCodeReferenceElement reference = statement.getImportReference();
                if (reference == null) {
                    return;
                }
                PsiClass imported = resolved instanceof PsiClass ? (PsiClass) resolved : null;
                String name = imported != null ? imported.getQualifiedName() : reference.getQualifiedName();
                if (name == null) {
                    return;
                }

                if (statement.isOnDemand() && statement instanceof PsiImportStatement
                        && !name.startsWith("java.") && !name.startsWith("javax.")
                        && !name.startsWith("lombok.") && !name.startsWith("sun.")) {
                    holder.registerProblem(statement, "请导入具体类，让 NC 检查能判断所属代码目录",
                            ProblemHighlightType.WARNING);
                    return;
                }
                if (CLOUD_LOCATOR.equals(name) && from != SourceScope.CLIENT) {
                    holder.registerProblem(statement, from.label + " 目录中请使用服务端 NCLocator",
                            ProblemHighlightType.WARNING);
                    return;
                }
                if (NC_LOCATOR.equals(name) && from == SourceScope.CLIENT
                        && NcVersionEnum.isNCCOrBIP(ProjectNCConfigUtil.getNCVersion(holder.getProject()))) {
                    holder.registerProblem(statement, "NCC/BIP 轻量端 client 目录通常使用 ServiceLocator",
                            ProblemHighlightType.WARNING);
                    return;
                }

                // 通过已解析类型定位其源目录，跨目录检查以实际文件位置为准。
                // Resolve the imported class to its source file so cross-directory checks use the actual file location.
                VirtualFile targetFile = imported == null || imported.getContainingFile() == null
                        ? null : imported.getContainingFile().getVirtualFile();
                SourceScope target = SourceScope.forFile(targetFile);
                if (target != null && target != from && target != SourceScope.PUBLIC) {
                    // 目录依赖禁用规则是错误，编辑器用原生红色标记。 Forbidden source dependencies use IDEA's native error marker.
                    holder.registerProblem(statement, from.label + " 目录不能导入 " + target.label + " 目录中的类",
                            ProblemHighlightType.GENERIC_ERROR);
                }
            }
        };
    }

    private enum SourceScope {
        PUBLIC("public"), PRIVATE("private"), CLIENT("client"), TEST("test");

        private final String label;

        SourceScope(String label) {
            this.label = label;
        }

        static SourceScope forFile(VirtualFile file) {
            if (file == null) {
                return null;
            }
            String path = file.getPath().replace('\\', '/').toLowerCase(Locale.ROOT);
            for (SourceScope scope : values()) {
                if (path.contains("/src/" + scope.label + "/")) {
                    return scope;
                }
            }
            return null;
        }
    }
}
