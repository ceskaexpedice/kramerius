package org.kramerius.importmets.convertor;

import org.kramerius.dc.OaiDcType;
import org.kramerius.importmets.valueobj.ConvertorConfig;
import org.kramerius.importmets.valueobj.Foxml;
import org.kramerius.importmets.valueobj.RelsExt;
import org.kramerius.mets.DivType;
import org.kramerius.mets.MdSecType;
import org.kramerius.mods.ModsDefinition;

import javax.xml.bind.Unmarshaller;
import java.util.List;

public class MetsMonographConvertor extends MetsPhysicalLogicalConvertor {
    private static final String MODEL_MAP_UNIT = "model:mapunit";
    private static final String MODEL_SHEETMUSIC_UNIT = "model:sheetmusicunit";
    private static final String MODEL_GRAPHIC_UNIT = "model:graphicunit";

    private boolean singleVolume;
    private Genre titleGenre = Genre.NONE;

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
    protected String mapModel(DivType div, String modsId) {
        return switch (divType(div)) {
            case "MONOGRAPH" -> {
                titleGenre = genreOf(modsId);
                if (titleGenre == Genre.NONE) {
                    // DMF uses the generic MODS genre "title" for all multi-volume titles.
                    titleGenre = div.getDiv().stream().filter(child -> "VOLUME".equals(divType(child)))
                            .map(child -> (MdSecType) firstItem(child.getDMDID()))
                            .filter(metadata -> metadata != null)
                            .map(metadata -> genreOf(metadata.getID()))
                            .filter(genre -> genre != Genre.NONE)
                            .findFirst().orElse(Genre.NONE);
                }
                yield modelFor(titleGenre, false);
            }
            case "VOLUME" -> {
                Genre genre = genreOf(modsId);
                yield modelFor(genre == Genre.NONE ? titleGenre : genre, !singleVolume);
            }
            default -> componentModel(divType(div));
        };
    }

    private Genre genreOf(String modsId) {
        OaiDcType dc = dcMap.get(modsId.replaceFirst("MODS", "DC"));
        if (dc != null) {
            for (var element : dc.getTitleOrCreatorOrSubject()) {
                if ("type".equalsIgnoreCase(element.getName().getLocalPart())) {
                    String value = element.getValue().getValue();
                    if (value == null) {
                        continue;
                    }
                    Genre genre = switch (value) {
                        case MODEL_MAP, MODEL_MAP_UNIT -> Genre.CARTOGRAPHIC;
                        case MODEL_SHEETMUSIC, MODEL_SHEETMUSIC_UNIT -> Genre.SHEETMUSIC;
                        case MODEL_GRAPHIC, MODEL_GRAPHIC_UNIT -> Genre.GRAPHIC;
                        default -> Genre.NONE;
                    };
                    if (genre != Genre.NONE) {
                        return genre;
                    }
                }
            }
        }
        ModsDefinition mods = modsMap.get(modsId);
        return mods == null ? Genre.NONE : getGenrefromMods(mods);
    }

    private String modelFor(Genre genre, boolean unit) {
        return switch (genre) {
            case CARTOGRAPHIC -> unit ? MODEL_MAP_UNIT : MODEL_MAP;
            case SHEETMUSIC -> unit ? MODEL_SHEETMUSIC_UNIT : MODEL_SHEETMUSIC;
            case GRAPHIC -> unit ? MODEL_GRAPHIC_UNIT : MODEL_GRAPHIC;
            case NONE -> unit ? MODEL_MONOGRAPH_UNIT : MODEL_MONOGRAPH;
        };
    }

    @Override
    protected String parentRelation(String model) {
        return switch (model) {
            case MODEL_MONOGRAPH_UNIT, MODEL_MAP_UNIT, MODEL_SHEETMUSIC_UNIT, MODEL_GRAPHIC_UNIT -> RelsExt.HAS_UNIT;
            default -> componentRelation(model);
        };
    }
}
