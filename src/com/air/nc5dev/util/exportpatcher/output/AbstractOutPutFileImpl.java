package com.air.nc5dev.util.exportpatcher.output;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import com.air.nc5dev.vo.FileContentVO;
import com.air.nc5dev.vo.ExportContentVO;

import java.io.File;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.BiConsumer;

/**
 * </br>
 * </br>
 * </br>
 *
 * @author 唐粟 Email:209308343@qq.com
 * @date 2024/11/26 0026 19:04
 * @project
 * @Version
 */
public abstract class AbstractOutPutFileImpl implements IOutPutFile {
    @Override
    public void outPut(ExportContentVO contentVO
            , FileContentVO file
            , BiConsumer<ExportContentVO, FileContentVO> befor
            , BiConsumer<ExportContentVO, FileContentVO> after) {

        if (befor != null) {
            befor.accept(contentVO, file);
        }

        if (file.getBefor() != null) {
            file.getBefor().accept(contentVO, file);
        }

        if (StrUtil.isAllNotBlank(file.getFile(), file.getFileTo())) {
            doOutPut(contentVO, file, new File(file.getFile()), new File(file.getFileTo()));
        }

        if (StrUtil.isAllNotBlank(file.getSrcFile(), file.getSrcFileTo())) {
            doOutPut(contentVO, file, new File(file.getSrcFile()), new File(file.getSrcFileTo()));
        }

        if (after != null) {
            after.accept(contentVO, file);
        }

        if (file.getAfter() != null) {
            file.getAfter().accept(contentVO, file);
        }
    }

    public void doOutPut(ExportContentVO contentVO, FileContentVO file, File from, File to) {
        visitCopies(file, from, to, (source, target) -> {
            contentVO.indicator.checkCanceled();
            contentVO.indicator.setText2(source.getPath() + " → " + relativeOutputPath(contentVO, target));
            FileUtil.copy(source, target, true);
        });
    }

    // 把源目录遍历和路径映射集中到同一入口，让预览看到实际复制目标。
    // Share source traversal and destination mapping so preview shows the paths the copy operation will use.
    public static void visitCopies(FileContentVO file, File from, File to, BiConsumer<File, File> consumer) {
        if (!from.exists() || (file.getFilter() != null && !file.getFilter().apply(from))) {
            return;
        }

        if (from.isFile()) {
            File target = to.getName().endsWith(from.getName()) ? to : new File(to, from.getName());
            consumer.accept(from, target);
            return;
        }

        File[] files = from.listFiles(File::isFile);
        Iterable<File> sources = file.isHasChildDir() ? FileUtil.loopFiles(from)
                : files == null ? java.util.Collections.emptyList() : Arrays.asList(files);
        for (File source : sources) {
            if (file.getFilter() == null || file.getFilter().apply(source)) {
                Path path = from.toPath().relativize(source.toPath());
                consumer.accept(source, to.toPath().resolve(path).toFile());
            }
        }
    }

    public static String relativeOutputPath(ExportContentVO options, File target) {
        Path root = new File(options.getOutPath()).getAbsoluteFile().getParentFile().toPath().normalize();
        Path path = target.toPath().toAbsolutePath().normalize();
        String relative = root.relativize(path).toString().replace(File.separatorChar, '/');
        return options.isFormat4Ygj() ? "replacement/" + relative : relative;
    }
}
