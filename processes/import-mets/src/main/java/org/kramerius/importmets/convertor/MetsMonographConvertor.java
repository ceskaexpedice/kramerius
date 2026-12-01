package org.kramerius.importmets.convertor;

import org.kramerius.importmets.valueobj.ConvertorConfig;
import org.kramerius.importmets.valueobj.Foxml;
import org.kramerius.importmets.valueobj.RelsExt;
import org.kramerius.mets.DivType;
import org.kramerius.mods.ModsDefinition;

import javax.xml.bind.Unmarshaller;
import java.util.List;

public class MetsMonographConvertor extends MetsScannedConvertor {
    private boolean singleVolume;
    private Genre specialGenre = Genre.NONE;

    public MetsMonographConvertor(ConvertorConfig config, Unmarshaller unmarshaller) {
        super(config, unmarshaller);
    }

    public static boolean supports(DivType root) {
        String type = divType(root);
        return ("MONOGRAPH".equals(type) || "VOLUME".equals(type) || componentModel(type) != null)
                && ("MONOGRAPH".equals(type) || !root.getDMDID().isEmpty())
                && supportsTree(root, divType -> "MONOGRAPH".equals(divType) || "VOLUME".equals(divType));
    }

    @Override
    protected void onModsLoaded(ModsDefinition mods) {
        if (specialGenre == Genre.NONE) {
            specialGenre = getGenrefromMods(mods);
        }
    }

    @Override
    protected Foxml processDiv(Foxml parent, DivType div) {
        if (!"MONOGRAPH".equals(divType(div)) || firstItem(div.getDMDID()) != null) {
            return super.processDiv(parent, div);
        }

        // The metadata-free wrapper promotes its first child and attaches the remaining children to it.
        singleVolume = true;
        List<DivType> children = div.getDiv();
        if (!children.isEmpty()) {
            Foxml volume = processDiv(null, children.get(0));
            for (int i = 1; i < children.size(); i++) {
                processDiv(volume, children.get(i));
            }
        }
        return null;
    }

    @Override
    protected String mapModel(String type) {
        return switch (type) {
            case "MONOGRAPH" -> monographModel();
            case "VOLUME" -> singleVolume ? monographModel() : MODEL_MONOGRAPH_UNIT;
            default -> componentModel(type);
        };
    }

    private String monographModel() {
        return switch (specialGenre) {
            case CARTOGRAPHIC -> MODEL_MAP;
            case SHEETMUSIC -> MODEL_SHEETMUSIC;
            case GRAPHIC -> MODEL_GRAPHIC;
            case NONE -> MODEL_MONOGRAPH;
        };
    }

    @Override
    protected String parentRelation(String model) {
        return MODEL_MONOGRAPH_UNIT.equals(model) ? RelsExt.HAS_UNIT : componentRelation(model);
    }
}
