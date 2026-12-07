package org.kramerius.importmets.convertor;

import org.kramerius.importmets.valueobj.ConvertorConfig;
import org.kramerius.importmets.valueobj.RelsExt;
import org.kramerius.mets.DivType;

import javax.xml.bind.Unmarshaller;
import java.util.Map;

public class MetsPeriodicalConvertor extends MetsPhysicalLogicalConvertor {
    private static final Map<String, String> MODELS = Map.of(
            "PERIODICAL_TITLE", MODEL_PERIODICAL,
            "PERIODICAL_VOLUME", MODEL_PERIODICAL_VOLUME,
            "ISSUE", MODEL_PERIODICAL_ITEM);

    public MetsPeriodicalConvertor(ConvertorConfig config, Unmarshaller unmarshaller) {
        super(config, unmarshaller);
    }

    public static boolean supports(DivType root) {
        return MODELS.containsKey(divType(root)) && !root.getDMDID().isEmpty() && supportsTree(root, MODELS::containsKey);
    }

    @Override
    protected String mapModel(DivType div, String modsId) {
        String type = divType(div);
        String model = MODELS.get(type);
        return model != null ? model : componentModel(type);
    }

    @Override
    protected String parentRelation(String model) {
        return switch (model) {
            case MODEL_PERIODICAL_VOLUME -> RelsExt.HAS_VOLUME;
            case MODEL_PERIODICAL_ITEM -> RelsExt.HAS_ITEM;
            default -> componentRelation(model);
        };
    }
}
