package com.air.org.infernus.idea.checkstyle.checker;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtil;
import com.intellij.openapi.roots.JavaProjectRootsUtil;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.air.org.infernus.idea.checkstyle.config.PluginConfigurationManager;
import com.air.org.infernus.idea.checkstyle.model.ConfigurationLocation;
import com.air.org.infernus.idea.checkstyle.model.NamedScopeHelper;
import com.air.org.infernus.idea.checkstyle.model.ScanScope;
import com.air.org.infernus.idea.checkstyle.util.FileTypes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.Optional;

final class PsiFileValidator {

    private PsiFileValidator() {
    }

    public static boolean isScannable(@Nullable final PsiFile psiFile,
                                      @NotNull final Optional<Module> module,
                                      @NotNull final PluginConfigurationManager pluginConfig,
                                      @Nullable final ConfigurationLocation overrideConfigLocation) {
        return psiFile != null
                && psiFile.isValid()
                && psiFile.isPhysical()
                // 二进制 PSI 没有可检查的文本，不能交给文档管理器。 Binary PSI must never be passed to the document manager.
                && !psiFile.getFileType().isBinary()
                && isValidFileType(psiFile, pluginConfig)
                && isInSource(psiFile, pluginConfig, overrideConfigLocation)
                && isScannableIfTest(psiFile, pluginConfig)
                && modulesMatch(psiFile, module)
                && !isGenerated(psiFile)
                && hasDocument(psiFile);
    }

    private static boolean hasDocument(final PsiFile psiFile) {
        return PsiDocumentManager.getInstance(psiFile.getProject()).getDocument(psiFile) != null;
    }

    private static boolean isValidFileType(final PsiFile psiFile,
                                           final PluginConfigurationManager pluginConfig) {
        return pluginConfig.getCurrent().getScanScope().includeNonJavaSources()
                || FileTypes.isJava(psiFile.getFileType());
    }

    private static boolean isScannableIfTest(final PsiFile psiFile,
                                             final PluginConfigurationManager pluginConfig) {
        return pluginConfig.getCurrent().getScanScope().includeTestClasses()
                || !isTestClass(psiFile);
    }

    private static boolean isGenerated(final PsiFile psiFile) {
        return JavaProjectRootsUtil.isInGeneratedCode(psiFile.getVirtualFile(), psiFile.getProject());
    }

    private static boolean isInSource(
            @NotNull final PsiFile psiFile,
            @NotNull final PluginConfigurationManager pluginConfig,
            @Nullable final ConfigurationLocation overrideConfigLocation) {
        final boolean shouldBeScanned = pluginConfig.getCurrent().getScanScope() == ScanScope.Everything
                || (psiFile.getVirtualFile() != null
                        && ProjectFileIndex.getInstance(psiFile.getProject()).isInSourceContent(psiFile.getVirtualFile()));
        return shouldBeScanned && isInNamedScopeIfPresent(
                psiFile,
                overrideConfigLocation != null
                        ? Collections.singletonList(overrideConfigLocation)
                        : pluginConfig.getCurrent().getActiveLocations());
    }

    /**
     * Returns true, if the given psiFile is contained in any named scope of the given pluginConfig.
     * If no NamedScope is provided, true will be returned.
     */
    private static boolean isInNamedScopeIfPresent(@NotNull final PsiFile psiFile,
                                                   final Collection<ConfigurationLocation> activeLocations) {
        // 未指定命名范围的规则适用于全部合格文件。 Rules without a named scope accept every eligible file.
        return activeLocations.isEmpty() || activeLocations.stream().anyMatch(location -> location.getNamedScope()
                .map(scope -> NamedScopeHelper.isFileInScope(psiFile, scope)).orElse(true));
    }

    private static boolean isTestClass(final PsiElement element) {
        final VirtualFile elementFile = element.getContainingFile().getVirtualFile();
        if (elementFile == null) {
            return false;
        }

        final Module module = ModuleUtil.findModuleForPsiElement(element);
        if (module == null) {
            return false;
        }

        final ModuleRootManager moduleRootManager = ModuleRootManager.getInstance(module);
        return moduleRootManager != null
                && moduleRootManager.getFileIndex().isInTestSourceContent(elementFile);
    }

    private static boolean modulesMatch(final PsiFile psiFile,
                                        final Optional<Module> module) {
        if (module.isEmpty()) {
            return true;
        }
        final Module elementModule = ModuleUtil.findModuleForPsiElement(psiFile);
        return elementModule != null && elementModule.equals(module.get());
    }

}
