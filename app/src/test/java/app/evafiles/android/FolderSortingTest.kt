package app.evafiles.android

import org.junit.Assert.*
import org.junit.Test

class FolderSortingTest {
    private val root=folderSortKey("local","/storage/emulated/0")
    private val down=folderSortKey("local","/storage/emulated/0/Download")
    
    @Test fun downloadsNewestDoesNotChangeTheRoot() {
        val rules=SortRules().current(down,FolderOrder.NEWEST)
        assertEquals(FolderOrder.NEWEST,rules.order(down))
        assertEquals(FolderOrder.NAME_ASC,rules.order(root))
        assertEquals(FolderOrder.NAME_ASC,rules.order(null))
        assertTrue(rules.current(down,FolderOrder.NAME_ASC).overrides.isEmpty())
    }

    @Test fun explicitAllUpdatesFoldersAndFutureDefaults() {
        val rules=SortRules().current(down,FolderOrder.OLDEST).all(FolderOrder.NEWEST)
        assertEquals(FolderOrder.NEWEST,rules.order(down))
        assertEquals(FolderOrder.NEWEST,rules.order(root))
        assertTrue(rules.overrides.isEmpty())
        assertEquals(FolderOrder.NAME_ASC,rules.current(root,FolderOrder.NAME_ASC).order(root))
    }

    @Test fun folderKeysSeparateProvidersAndSegmentsWithoutStoringInputs() {
        assertEquals(down,folderSortKey("local","/storage/emulated/0/Download"))
        assertTrue(down.matches(Regex("f_[0-9a-f]{64}")))
        assertNotEquals(root,down)
        assertNotEquals(folderSortKey("net","a","b/c"),folderSortKey("net","a/b","c"))
        assertNotEquals(folderSortKey("saf","provider-A","item"),folderSortKey("saf","provider-B","item"))
    }

    @Test fun newestAndOldestPutMissingOrInvalidDatesLast() {
        val rows=listOf(
            PaneFile("d","Афиша",true,modifiedAt=500),
            PaneFile("a","Схема",false,modifiedAt=2000),
            PaneFile("b","Ярлык",false,modifiedAt=null),
            PaneFile("c","Архив",false,modifiedAt=0),
            PaneFile("e","Схема",false,modifiedAt=2000)
        )
        assertEquals(listOf("d","a","e","c","b"),sortedFolderRows(rows,FolderOrder.NEWEST).map{it.id})
        assertEquals(listOf("d","a","e","c","b"),sortedFolderRows(rows,FolderOrder.OLDEST).map{it.id})
        assertEquals("Дата неизвестна",modificationLabel(null))
    }

    @Test fun nameOrderIsCyrillicWithDirectoriesFirstBothWays() {
        val rows=listOf(
            PaneFile("1","Ящик",true),
            PaneFile("2","Архив",false),
            PaneFile("3","Смета",false),
            PaneFile("4","Бумаги",true)
        )
        assertEquals(listOf("4","1","2","3"),sortedFolderRows(rows,FolderOrder.NAME_ASC).map{it.id})
        assertEquals(listOf("1","4","3","2"),sortedFolderRows(rows,FolderOrder.NAME_DESC).map{it.id})
    }
    @Test fun nestedModificationNotBirthTimeChangesOnlyFolderBucket() {
        val rows=listOf(
            PaneFile("newestFile","newest.txt",false,modifiedAt=1300,createdAt=1),
            PaneFile("newerDirectoryEntry","Beta",true,modifiedAt=500,createdAt=800),
            PaneFile("editedContents","Alpha",true,modifiedAt=50,createdAt=1,contentsModifiedAt=900),
            PaneFile("oldFile","old.txt",false,modifiedAt=100,createdAt=99_000),
            PaneFile("unknownDirectory","Unknown",true,createdAt=99_000)
        )
        assertEquals(listOf("editedContents","newerDirectoryEntry","unknownDirectory","newestFile","oldFile"),
          sortedFolderRows(rows,FolderOrder.NEWEST).map{it.id})
        assertEquals(listOf("newerDirectoryEntry","editedContents","unknownDirectory","oldFile","newestFile"),
          sortedFolderRows(rows,FolderOrder.OLDEST).map{it.id})
    }
    @Test fun disablingFolderFirstMixesTypesInBothDirectionsAndPersistsAcrossRuleChanges(){
        val rows=listOf(
            PaneFile("d","Beta",true,modifiedAt=50,contentsModifiedAt=200),
            PaneFile("a","Alpha",false,modifiedAt=400),
            PaneFile("c","Gamma",false,modifiedAt=100),
            PaneFile("u","Unknown",true)
        )
        val mixed=SortRules().withFoldersFirst(false).current(down,FolderOrder.NEWEST)
        assertFalse(mixed.foldersFirst)
        assertFalse(mixed.all(FolderOrder.OLDEST).foldersFirst)
        assertEquals(FolderOrder.NEWEST,mixed.withFoldersFirst(true).order(down))
        assertEquals(listOf("a","d","c","u"),sortedFolderRows(rows,FolderOrder.NEWEST,false).map{it.id})
        assertEquals(listOf("c","d","a","u"),sortedFolderRows(rows,FolderOrder.OLDEST,false).map{it.id})
        assertEquals(listOf("a","d","c","u"),sortedFolderRows(rows,FolderOrder.NAME_ASC,false).map{it.id})
        assertEquals(listOf("u","c","d","a"),sortedFolderRows(rows,FolderOrder.NAME_DESC,false).map{it.id})
        assertEquals(listOf("d","u","a","c"),sortedFolderRows(rows,FolderOrder.NEWEST,true).map{it.id})
    }
}
