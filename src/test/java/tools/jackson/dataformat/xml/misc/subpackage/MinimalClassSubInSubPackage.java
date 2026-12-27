package tools.jackson.dataformat.xml.misc.subpackage;

import tools.jackson.dataformat.xml.misc.MinimalClassSubPackageTest;

// Needs to be in different package than its (annotated) super type
public class MinimalClassSubInSubPackage extends MinimalClassSubPackageTest.SuperType
{
    public int c = 2;
}
