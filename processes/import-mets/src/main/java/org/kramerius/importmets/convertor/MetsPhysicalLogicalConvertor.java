package org.kramerius.importmets.convertor;

import cz.incad.kramerius.utils.conf.KConfiguration;
import org.kramerius.importmets.valueobj.ConvertorConfig;
import org.kramerius.importmets.valueobj.Foxml;
import org.kramerius.importmets.valueobj.RelsExt;
import org.kramerius.importmets.valueobj.ServiceException;
import org.kramerius.mets.DivType;
import org.kramerius.mets.MdSecType;
import org.kramerius.mets.Mets;
import org.kramerius.mets.StructLinkType.SmLink;
import org.kramerius.mets.StructMapType;

import javax.xml.bind.Unmarshaller;
import java.util.Locale;
import java.util.function.Predicate;

abstract class MetsPhysicalLogicalConvertor extends BaseConvertor {

    MetsPhysicalLogicalConvertor(ConvertorConfig config, Unmarshaller unmarshaller) {
        super(config, unmarshaller);
    }

    @Override
    protected final void processStructMap(Mets mets) {
        for (StructMapType map : mets.getStructMap()) {
            if ("PHYSICAL".equalsIgnoreCase(map.getTYPE())) {
                processPhysicalMap(map);
            } else {
                processDiv(null, map.getDiv());
            }
        }
        if (mets.getStructLink() != null) {
            processStructLinks(mets);
        }
    }

    protected Foxml processDiv(Foxml parent, DivType div) {
        String type = divType(div);
        if ("PAGE".equals(type)) {
            return null;
        }
        MdSecType mods = (MdSecType) firstItem(div.getDMDID());
        if (mods == null) {
            collectAlto(parent, div);
            return null;
        }

        String model = mapModel(div, mods.getID());
        Foxml object = createMetadataObject(mods.getID(), model);
        if (parent != null) {
            parent.getRe().addRelation(parentRelation(model), object.getPid(), false);
        }
        objects.put(div.getID(), object);
        for (DivType child : div.getDiv()) {
            processDiv(object, child);
        }
        return object;
    }

    protected abstract String mapModel(DivType div, String modsId);

    protected abstract String parentRelation(String model);

    protected static String componentModel(String type) {
        return switch (type) {
            case "ARTICLE" -> MODEL_ARTICLE;
            case "SUPPLEMENT", "SUPPL" -> MODEL_SUPPLEMENT;
            case "PICTURE" -> MODEL_PICTURE;
            case "CHAPTER" -> MODEL_INTERNAL_PART;
            default -> null;
        };
    }

    protected static String componentRelation(String model) {
        return switch (model) {
            case MODEL_ARTICLE, MODEL_SUPPLEMENT, MODEL_PICTURE, MODEL_INTERNAL_PART -> RelsExt.HAS_INT_COMP_PART;
            default -> throw new ServiceException("Unsupported model mapping in logical structure: " + model);
        };
    }

    protected static String divType(DivType div) {
        return div.getTYPE() == null ? "" : div.getTYPE().toUpperCase(Locale.ROOT);
    }

    protected static boolean supportsTree(DivType div, Predicate<String> supportsType) {
        String type = divType(div);
        if ("PAGE".equals(type)) {
            return true;
        }
        if ("SOUNDCOLLECTION".equals(type) && !supportsType.test(type)) {
            return false;
        }
        if (div.getDMDID().isEmpty() && !"MONOGRAPH".equals(type)) {
            return true; // Metadata-free logical fragments only contribute ALTO.
        }
        return (supportsType.test(type) || componentModel(type) != null)
                && div.getDiv().stream().allMatch(child -> supportsTree(child, supportsType));
    }

    protected boolean ownsPage(Foxml parent, String from) {
        return from.startsWith("ISSUE") || from.startsWith("VOLUME") || from.startsWith("SUPPLEMENT");
    }

    protected void processStructLinks(Mets mets) {
        boolean pagesFirst = KConfiguration.getInstance().getConfiguration().getBoolean("convert.pagesFirst", true);
        for (Object link : mets.getStructLink().getSmLinkOrSmLinkGrp()) {
            if (!(link instanceof SmLink smLink)) {
                continue;
            }
            String from = smLink.getFrom();
            String to = smLink.getTo();
            if (from == null || to == null) {
                continue;
            }
            Foxml parent = objects.get(from);
            Foxml page = objects.get(to);
            if (parent == null || page == null) {
                log.warn("Invalid structLink from: " + from + " to: " + to);
                continue;
            }
            if (ownsPage(parent, from)) {
                copyRepresentativeImage(parent, page);
                addPageRelation(parent, page.getPid(), pagesFirst);
            } else {
                parent.getRe().addRelation(RelsExt.IS_ON_PAGE, page.getPid(), false);
            }
        }
    }
}
