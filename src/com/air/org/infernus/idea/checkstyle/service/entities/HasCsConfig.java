//
// Source code recreated from a .class file by IntelliJ IDEA
// (powered by FernFlower decompiler)
//

package com.air.org.infernus.idea.checkstyle.service.entities;

import com.puppycrawl.tools.checkstyle.api.Configuration;
import com.air.org.infernus.idea.checkstyle.csapi.CheckstyleInternalObject;

public interface HasCsConfig extends CheckstyleInternalObject {
    Configuration getConfiguration();
}
