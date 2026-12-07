package org.kramerius.importmets.convertor;

import org.kramerius.importmets.valueobj.ConvertorConfig;
import org.kramerius.importmets.valueobj.Foxml;
import org.kramerius.importmets.valueobj.RelsExt;
import org.kramerius.mets.DivType;
import org.kramerius.mets.MdSecType;

import javax.xml.bind.Unmarshaller;

public class MetsCollectionUnitConvertor extends MetsPhysicalLogicalConvertor {

    private static final String MODEL_UNITCOLLECTION = "model:unitcollection";
    private static final String MODEL_DIRECTORY = "model:directory";
    private static final String MODEL_UNIT = "model:unit";

    public MetsCollectionUnitConvertor(ConvertorConfig config, Unmarshaller unmarshaller) {
        super(config, unmarshaller);
    }

    public static boolean supports(DivType logicalRoot, DivType physicalRoot) {
        if (!"UNITCOLLECTION".equals(divType(logicalRoot)) || logicalRoot.getDMDID().isEmpty()
                || !"UNIT".equals(divType(physicalRoot)) || logicalRoot.getDiv().size() != 1) {
            return false;
        }
        DivType unit = logicalRoot.getDiv().getFirst();
        if ("DIRECTORY".equals(divType(unit))) {
            if (unit.getDMDID().isEmpty() || unit.getDiv().size() != 1) {
                return false;
            }
            unit = unit.getDiv().getFirst();
        }
        return "UNIT".equals(divType(unit)) && !unit.getDMDID().isEmpty() && supportsTree(unit, "UNIT"::equals);
    }

    @Override
    protected String mapModel(DivType div, String modsId) {
        String type = divType(div);
        return switch (type) {
            case "UNITCOLLECTION" -> MODEL_UNITCOLLECTION;
            case "DIRECTORY" -> MODEL_DIRECTORY;
            case "UNIT" -> MODEL_UNIT;
            default -> componentModel(type);
        };
    }

    @Override
    protected String parentRelation(String model) {
        return switch (model) {
            // Use an ownership predicate supported by Akubra's processing index.
            case MODEL_DIRECTORY, MODEL_UNIT -> RelsExt.HAS_UNIT;
            default -> componentRelation(model);
        };
    }

    @Override
    protected void processPage(DivType pageDiv) {
        for (Object reference : pageDiv.getDMDID()) {
            if (reference instanceof MdSecType metadata && modsMap.get(metadata.getID()) != null) {
                processPage(pageDiv, metadata.getID());
                return;
            }
        }
        super.processPage(pageDiv);
    }

    @Override
    protected boolean ownsPage(Foxml parent, String from) {
        return parent.getRe().getRelations().stream()
                .anyMatch(relation -> RelsExt.HAS_MODEL.equals(relation.getKey()) && MODEL_UNIT.equals(relation.getId()));
    }
}
