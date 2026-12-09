package cz.kramerius.searchIndex.indexer.execution;

import org.ceskaexpedice.akubra.AkubraRepository;
import org.ceskaexpedice.akubra.impl.DatastreamContentWrapperImpl;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.ceskaexpedice.akubra.KnownDatastreams.AUDIO_MP3;
import static org.ceskaexpedice.akubra.KnownDatastreams.AUDIO_WAV;
import static org.easymock.EasyMock.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class IndexerAudioLengthTest {

    private static final String PID = "uuid:test-track";
    private static final Path SAMPLES = Path.of("src/test/resources/extraction/audio");

    @Test
    void measuresMp3WhenThereIsNoWav() throws IOException {
        AkubraRepository repository = strictMock(AkubraRepository.class);
        expect(repository.datastreamExists(PID, AUDIO_WAV)).andReturn(false);
        expectMp3(repository);
        replay(repository);

        assertEquals(Integer.valueOf(28), Indexer.detectAudioLength(repository, PID));
        verify(repository);
    }

    @Test
    void prefersWavWhenItProvidesADuration() throws IOException {
        AkubraRepository repository = strictMock(AkubraRepository.class);
        try (var wav = Files.newInputStream(SAMPLES.resolve("file_example_WAV_1MG.wav"))) {
            expect(repository.datastreamExists(PID, AUDIO_WAV)).andReturn(true);
            expect(repository.getDatastreamContent(PID, AUDIO_WAV)).andReturn(new DatastreamContentWrapperImpl(wav));
            replay(repository);

            assertEquals(Integer.valueOf(34), Indexer.detectAudioLength(repository, PID));
            verify(repository);
        }
    }

    @Test
    void fallsBackToMp3WhenWavCannotBeRead() throws IOException {
        AkubraRepository repository = strictMock(AkubraRepository.class);
        expect(repository.datastreamExists(PID, AUDIO_WAV)).andReturn(true);
        expect(repository.getDatastreamContent(PID, AUDIO_WAV)).andReturn(new DatastreamContentWrapperImpl(new ByteArrayInputStream(new byte[0])));
        expectMp3(repository);
        replay(repository);

        assertEquals(Integer.valueOf(28), Indexer.detectAudioLength(repository, PID));
        verify(repository);
    }

    private static void expectMp3(AkubraRepository repository) throws IOException {
        var mp3 = new ByteArrayInputStream(Files.readAllBytes(SAMPLES.resolve("file_example_MP3_700KB.mp3")));
        expect(repository.datastreamExists(PID, AUDIO_MP3)).andReturn(true);
        expect(repository.getDatastreamContent(PID, AUDIO_MP3)).andReturn(new DatastreamContentWrapperImpl(mp3));
    }
}
