package org.kramerius.importmets.convertor;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Multimap;
import cz.incad.kramerius.utils.conf.KConfiguration;
import org.kramerius.dc.OaiDcType;
import org.kramerius.importmets.valueobj.ConvertorConfig;
import org.kramerius.importmets.valueobj.FileDescriptor;
import org.kramerius.importmets.valueobj.Foxml;
import org.kramerius.importmets.valueobj.RelsExt;
import org.kramerius.importmets.valueobj.ServiceException;
import org.kramerius.importmets.valueobj.StreamFileType;
import org.kramerius.mets.DivType;
import org.kramerius.mets.DivType.Fptr;
import org.kramerius.mets.FileType;
import org.kramerius.mets.Mets;
import org.kramerius.mets.StructLinkType.SmLink;
import org.kramerius.mets.StructMapType;

import javax.xml.bind.Unmarshaller;

public class MetsSoundConvertor extends MetsPhysicalLogicalConvertor {

    private final Multimap<String, FileDescriptor> audioFiles = ArrayListMultimap.create();
    private String soundCollectionId;

    public MetsSoundConvertor(ConvertorConfig config, Unmarshaller unmarshaller) {
        super(config, unmarshaller);
    }

    public static boolean supports(DivType root) {
        return soundModel(divType(root)) != null && !root.getDMDID().isEmpty()
                && supportsTree(root, type -> soundModel(type) != null);
    }

    @Override
    protected Foxml processDiv(Foxml parent, DivType div) {
        if ("SOUNDCOLLECTION".equalsIgnoreCase(div.getTYPE())) {
            soundCollectionId = div.getID();
        }
        return super.processDiv(parent, div);
    }

    @Override
    protected String mapModel(DivType div, String modsId) {
        String type = divType(div);
        String model = soundModel(type);
        return model != null ? model : componentModel(type);
    }

    @Override
    protected String parentRelation(String model) {
        String relation = soundRelation(model);
        return relation != null ? relation : componentRelation(model);
    }

    private static String soundModel(String type) {
        if ("SOUNDCOLLECTION".equalsIgnoreCase(type)) {
            return MODEL_SOUND_RECORDING;
        }
        if ("SOUNDRECORDING".equalsIgnoreCase(type)) {
            return MODEL_SOUND_UNIT;
        }
        if ("SOUNDPART".equalsIgnoreCase(type)) {
            return MODEL_TRACK;
        }
        return null;
    }

    private static String soundRelation(String model) {
        if (MODEL_SOUND_UNIT.equalsIgnoreCase(model)) {
            return RelsExt.HAS_SOUND_UNIT;
        }
        if (MODEL_TRACK.equalsIgnoreCase(model)) {
            return RelsExt.CONTAINS_TRACK;
        }
        return null;
    }

    @Override
    protected void processPhysicalMap(StructMapType map) {
        for (DivType div : map.getDiv().getDiv()) {
            if ("SOUND".equalsIgnoreCase(div.getTYPE()) || "SOUNDPART".equalsIgnoreCase(div.getTYPE())) {
                collectAudioFiles(div);
            } else {
                processPage(div);
            }
        }
    }

    private void collectAudioFiles(DivType div) {
        div.getDiv().forEach(this::collectAudioFiles);
        for (Fptr fptr : div.getFptr()) {
            FileType file = (FileType) fptr.getFILEID();
            FileDescriptor descriptor = fileMap.get(file.getID());
            if (descriptor == null) {
                throw new ServiceException("Invalid audiofile pointer:" + file.getID());
            }
            audioFiles.put(div.getID(), descriptor);
        }
    }

    @Override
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
            Foxml target = objects.get(to);
            boolean audioTarget = to.startsWith("DIV_STOPA") || to.startsWith("DIV_AUDIO");
            Foxml part = objects.get(from);
            if (part == null || (target == null && !audioTarget)) {
                log.warn("Invalid structLink from: " + from + " to: " + to);
                continue;
            }
            if (from.startsWith("ISSUE") || from.startsWith("VOLUME") || (from.startsWith("SUPPLEMENT") && soundCollectionId == null)) {
                copyRepresentativeImage(part, target);
                addPageRelation(part, target.getPid(), pagesFirst);
            } else if (from.startsWith("SOUNDCOLLECTION") || from.startsWith("SOUNDRECORDING") || from.startsWith("SOUNDPART")) {
                if (!audioTarget) {
                    addPageRelation(part, target.getPid(), pagesFirst);
                } else if (from.startsWith("SOUNDPART")) {
                    attachAudioFiles(part, to);
                } else if (from.startsWith("SOUNDRECORDING")) {
                    attachAudioFiles(createTrack(part), to);
                } else {
                    log.warn("Invalid structLink from: " + from + " to: " + to);
                }
            } else {
                part.getRe().addRelation(RelsExt.IS_ON_PAGE, target.getPid(), false);
                if (soundCollectionId != null) {
                    Foxml soundCollection = objects.get(soundCollectionId);
                    if (soundCollection != null) {
                        addPageRelation(soundCollection, target.getPid(), pagesFirst);
                    }
                }
            }
        }
    }

    private void attachAudioFiles(Foxml track, String divId) {
        var files = audioFiles.get(divId);
        boolean userAudio = KConfiguration.getInstance().getConfiguration().getBoolean("convert.userAudio", true);
        StreamFileType skippedType = userAudio ? StreamFileType.MASTER_AUDIO : StreamFileType.USER_AUDIO;
        boolean useSourceWav = !userAudio && files.stream().noneMatch(file -> file.getFileType() == StreamFileType.MASTER_AUDIO);
        for (FileDescriptor descriptor : files) {
            if (useSourceWav && descriptor.getFileType() == StreamFileType.SOURCE_AUDIO) {
                track.addFiles(new FileDescriptor(descriptor.getFilename(), StreamFileType.MASTER_AUDIO));
            } else if (descriptor.getFileType() != skippedType) {
                track.addFiles(descriptor);
            }
        }
    }

    private Foxml createTrack(Foxml part) {
        String pid = pid(generateUUID());
        String title = getTitlefromMods(part.getMods());
        Foxml track = new Foxml();
        track.setPid(pid);
        track.setTitle(title);
        OaiDcType trackDc = createDC(pid, title);
        setDCModelAndPolicy(trackDc, MODEL_TRACK, policyID);
        track.setDc(trackDc);
        track.setMods(part.getMods());
        RelsExt relations = new RelsExt(pid, MODEL_TRACK);
        relations.addRelation(RelsExt.POLICY, policyID, true);
        track.setRe(relations);
        part.getRe().addRelation(RelsExt.CONTAINS_TRACK, pid, false);
        objects.put(pid, track);
        return track;
    }
}
