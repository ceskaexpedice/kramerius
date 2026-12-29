package org.kramerius.importmets.convertor;

import org.kramerius.importmets.valueobj.ConvertorConfig;
import org.kramerius.importmets.valueobj.Foxml;
import org.kramerius.importmets.valueobj.RelsExt;
import org.kramerius.importmets.valueobj.ServiceException;
import org.kramerius.mets.DivType;
import org.kramerius.mets.DivType.Fptr;
import org.kramerius.mets.FileType;
import org.kramerius.mets.MdSecType;
import org.kramerius.mets.Mets;
import org.kramerius.mets.StructMapType;

import javax.xml.bind.Unmarshaller;
import java.util.Locale;

public class MetsElectronicConvertor extends BaseConvertor {

    public MetsElectronicConvertor(ConvertorConfig config, Unmarshaller unmarshaller) {
        super(config, unmarshaller);
    }

    public static boolean supports(Mets mets) {
        if (mets == null || mets.getStructMap().size() != 1) {
            return false;
        }
        StructMapType map = mets.getStructMap().get(0);
        DivType root = map.getDiv();
        if (map.getTYPE() != null || root == null) {
            return false;
        }
        return isRoot(root);
    }

    private static boolean isRoot(DivType div) {
        DivType root = unwrapDocument(div);
        if ("TITLE".equalsIgnoreCase(root.getTYPE()) && !root.getDMDID().isEmpty()) {
            return root.getDiv().stream().map(MetsElectronicConvertor::unwrapDocument)
                    .allMatch(child -> isVolume(child) || isFile(child));
        }
        return isVolume(root) || isPeriodicalTree(root, "PERIODICAL_TITLE");
    }

    private static boolean isVolume(DivType div) {
        return "VOLUME".equalsIgnoreCase(div.getTYPE()) && !div.getDMDID().isEmpty()
                && div.getDiv().stream().map(MetsElectronicConvertor::unwrapDocument).allMatch(MetsElectronicConvertor::isFile);
    }

    private static boolean isPeriodicalTree(DivType div, String type) {
        if (!type.equalsIgnoreCase(div.getTYPE()) || div.getDMDID().isEmpty()) {
            return false;
        }
        return div.getDiv().stream().allMatch(child -> switch (type) {
            case "PERIODICAL_TITLE" -> isPeriodicalTree(child, "PERIODICAL_VOLUME");
            case "PERIODICAL_VOLUME" -> isPeriodicalTree(child, "ISSUE");
            case "ISSUE" -> isFile(unwrapDocument(child)) || isPeriodicalTree(child, "SUPPLEMENT");
            case "SUPPLEMENT" -> isFile(unwrapDocument(child));
            default -> false;
        });
    }

    private static DivType unwrapDocument(DivType div) {
        while ("DOCUMENT".equalsIgnoreCase(div.getTYPE()) && div.getDiv().size() == 1) {
            div = div.getDiv().getFirst();
        }
        return div;
    }

    private static boolean isFile(DivType div) {
        return "FILE".equalsIgnoreCase(div.getTYPE()) && div.getDMDID().isEmpty() && div.getDiv().isEmpty();
    }

    @Override
    protected void processStructMap(Mets mets) {
        processDiv(null, mets.getStructMap().getFirst().getDiv());
    }

    private void processDiv(Foxml parent, DivType div) {
        String type = div.getTYPE();
        if ("DOCUMENT".equalsIgnoreCase(type)) {
            processDiv(parent, div.getDiv().getFirst());
            return;
        }
        if ("FILE".equalsIgnoreCase(type)) {
            for (Fptr fptr : div.getFptr()) {
                if (!(fptr.getFILEID() instanceof FileType file) || !fileMap.containsKey(file.getID())) {
                    throw new ServiceException("Unresolved electronic FILE pointer in div " + div.getID());
                }
                parent.addFiles(fileMap.get(file.getID()));
            }
            return;
        }

        MdSecType mods = (MdSecType) firstItem(div.getDMDID());
        String model = switch (type.toUpperCase(Locale.ROOT)) {
            case "PERIODICAL_TITLE" -> MODEL_PERIODICAL;
            case "PERIODICAL_VOLUME" -> MODEL_PERIODICAL_VOLUME;
            case "ISSUE" -> MODEL_PERIODICAL_ITEM;
            case "SUPPLEMENT" -> MODEL_SUPPLEMENT;
            default -> parent == null ? MODEL_MONOGRAPH : MODEL_MONOGRAPH_UNIT;
        };
        Foxml object = createMetadataObject(mods.getID(), model);
        if (parent != null) {
            String relation = switch (model) {
                case MODEL_PERIODICAL_VOLUME -> RelsExt.HAS_VOLUME;
                case MODEL_PERIODICAL_ITEM -> RelsExt.HAS_ITEM;
                case MODEL_SUPPLEMENT -> RelsExt.HAS_INT_COMP_PART;
                default -> RelsExt.HAS_UNIT;
            };
            parent.getRe().addRelation(relation, object.getPid(), false);
        }
        objects.put(div.getID(), object);
        for (DivType child : div.getDiv()) {
            processDiv(object, child);
        }
    }
}
