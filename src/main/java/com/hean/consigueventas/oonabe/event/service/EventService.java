package com.hean.consigueventas.oonabe.event.service;

import com.hean.consigueventas.oonabe.common.enums.AttendanceStatus;
import com.hean.consigueventas.oonabe.common.enums.BookingStatus;
import com.hean.consigueventas.oonabe.common.enums.EventOccurrenceStatus;
import com.hean.consigueventas.oonabe.booking.exception.BookingConflictException;
import com.hean.consigueventas.oonabe.rewards.Service.AttendancePointsService;

import com.hean.consigueventas.oonabe.campaign.service.CampaignBadgeLookup;
import com.hean.consigueventas.oonabe.category.entity.Category;
import com.hean.consigueventas.oonabe.category.repository.CategoryRepository;
import com.hean.consigueventas.oonabe.common.enums.EventModality;
import com.hean.consigueventas.oonabe.common.enums.EventStatus;
import com.hean.consigueventas.oonabe.common.exception.BusinessLogicException;
import com.hean.consigueventas.oonabe.common.exception.ResourceNotFoundException;
import com.hean.consigueventas.oonabe.event.dto.request.CreateEventUpsertRequest;
import com.hean.consigueventas.oonabe.event.dto.request.EventFilterRequest;
import com.hean.consigueventas.oonabe.event.dto.request.EventOccurrenceRequest;
import com.hean.consigueventas.oonabe.event.dto.request.EventOccurrenceStatusUpdateRequest;
import com.hean.consigueventas.oonabe.event.dto.request.EventStatusUpdateRequest;
import com.hean.consigueventas.oonabe.event.dto.request.EventUpsertRequest;
import com.hean.consigueventas.oonabe.event.dto.response.CreateEventResponse;
import com.hean.consigueventas.oonabe.event.dto.response.EventCardResponse;
import com.hean.consigueventas.oonabe.event.dto.response.EventDetailResponse;
import com.hean.consigueventas.oonabe.event.dto.response.EventImageResponse;
import com.hean.consigueventas.oonabe.event.dto.response.EventManagementResponse;
import com.hean.consigueventas.oonabe.event.dto.response.EventOccurrenceResponse;
import com.hean.consigueventas.oonabe.event.dto.response.EventResponse;
import com.hean.consigueventas.oonabe.event.entity.Event;
import com.hean.consigueventas.oonabe.event.entity.EventImage;
import com.hean.consigueventas.oonabe.event.entity.EventOccurrence;
import com.hean.consigueventas.oonabe.event.entity.MeetingLink;
import com.hean.consigueventas.oonabe.event.mapper.EventMapper;
import com.hean.consigueventas.oonabe.event.mapper.EventOccurrenceMapper;
import com.hean.consigueventas.oonabe.event.mapper.MeetingLinkMapper;
import com.hean.consigueventas.oonabe.booking.entity.EventAttendee;
import com.hean.consigueventas.oonabe.booking.repository.EventAttendeeRepository;
import com.hean.consigueventas.oonabe.booking.service.BookingTransitions;
import com.hean.consigueventas.oonabe.booking.service.EventCancellationService;
import com.hean.consigueventas.oonabe.event.dto.response.EventOccurrenceAttendeeDto;
import com.hean.consigueventas.oonabe.event.repository.EventImageRepository;
import com.hean.consigueventas.oonabe.event.repository.EventOccurrenceRepository;
import com.hean.consigueventas.oonabe.event.repository.EventRepository;
import com.hean.consigueventas.oonabe.event.repository.MeetingLinkRepository;
import com.hean.consigueventas.oonabe.event.specification.EventSpecification;
import com.hean.consigueventas.oonabe.experienceType.entity.ExperienceType;
import com.hean.consigueventas.oonabe.experienceType.repository.ExperienceTypeRepository;
import com.hean.consigueventas.oonabe.masterdata.entity.City;
import com.hean.consigueventas.oonabe.masterdata.entity.Location;
import com.hean.consigueventas.oonabe.masterdata.mapper.LocationMapper;
import com.hean.consigueventas.oonabe.masterdata.repository.CityRepository;
import com.hean.consigueventas.oonabe.masterdata.repository.LocationRepository;
import com.hean.consigueventas.oonabe.profileProfesional.entity.SpecialistProfile;
import com.hean.consigueventas.oonabe.profileProfesional.repository.SpecialistProfileRepository;
import com.hean.consigueventas.oonabe.profileProfesional.service.LocalImageStorageService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import org.springframework.security.access.AccessDeniedException;

@Service
public class EventService {

    private static final int MAX_EVENT_IMAGES = 8;

    private final EventRepository eventRepository;
    private final EventOccurrenceRepository occurrenceRepository;
    private final MeetingLinkRepository meetingLinkRepository;
    private final LocationRepository locationRepository;
    private final CityRepository cityRepository;
    private final CategoryRepository categoryRepository;
    private final ExperienceTypeRepository experienceTypeRepository;
    private final SpecialistProfileRepository specialistProfileRepository;
    private final EventAttendeeRepository eventAttendeeRepository;
    private final AttendancePointsService attendancePoints;
    private final EventCancellationService eventCancellation;

    private final EventMapper eventMapper;
    private final EventOccurrenceMapper occurrenceMapper;
    private final MeetingLinkMapper meetingLinkMapper;
    private final LocationMapper locationMapper;
    private final EventCardAssembler eventCardAssembler;
    private final EventImageRepository eventImageRepository;
    private final LocalImageStorageService imageStorageService;
    private final CampaignBadgeLookup campaignBadgeLookup;
    private final Clock clock;

    public EventService(EventRepository eventRepository,
                        EventOccurrenceRepository occurrenceRepository,
                        MeetingLinkRepository meetingLinkRepository,
                        LocationRepository locationRepository,
                        CityRepository cityRepository,
                        CategoryRepository categoryRepository,
                        ExperienceTypeRepository experienceTypeRepository,
                        SpecialistProfileRepository specialistProfileRepository,
                        EventMapper eventMapper,
                        EventOccurrenceMapper occurrenceMapper,
                        MeetingLinkMapper meetingLinkMapper,
                        LocationMapper locationMapper,
                        EventCardAssembler eventCardAssembler,
                        EventAttendeeRepository eventAttendeeRepository,
                        AttendancePointsService attendancePoints,
                        EventCancellationService eventCancellation,
                        EventImageRepository eventImageRepository,
                        LocalImageStorageService imageStorageService,
                        CampaignBadgeLookup campaignBadgeLookup,
                        Clock clock) {
        this.eventRepository = eventRepository;
        this.occurrenceRepository = occurrenceRepository;
        this.meetingLinkRepository = meetingLinkRepository;
        this.locationRepository = locationRepository;
        this.cityRepository = cityRepository;
        this.categoryRepository = categoryRepository;
        this.experienceTypeRepository = experienceTypeRepository;
        this.specialistProfileRepository = specialistProfileRepository;
        this.eventMapper = eventMapper;
        this.occurrenceMapper = occurrenceMapper;
        this.meetingLinkMapper = meetingLinkMapper;
        this.locationMapper = locationMapper;
        this.eventCardAssembler = eventCardAssembler;
        this.eventAttendeeRepository = eventAttendeeRepository;
        this.attendancePoints = attendancePoints;
        this.eventCancellation = eventCancellation;
        this.eventImageRepository = eventImageRepository;
        this.imageStorageService = imageStorageService;
        this.campaignBadgeLookup = campaignBadgeLookup;
        this.clock = clock;
    }

    @Transactional
    public CreateEventResponse create(CreateEventUpsertRequest request, Long userId, boolean admin) {
        Event event = eventMapper.toEntity(request.event());
        event.setCurrency(request.event().currency().toUpperCase(Locale.ROOT));

        event.setCategory(resolveActiveCategory(request.event().categoryId()));
        event.setExperienceType(resolveActiveExperienceType(request.event().experienceTypeId()));

        SpecialistProfile specialist = resolveManagedSpecialist(request.event().specialistId(), userId, admin);
        event.setSpecialist(specialist);

        Event savedEvent = eventRepository.save(event);
        EventOccurrence occurrence = occurrenceMapper.toEntity(request.occurrence());
        occurrence.setEvent(savedEvent);
        configureOccurrence(occurrence, savedEvent, request.occurrence());
        EventOccurrence savedOccurrence = persistOccurrence(occurrence);
        EventResponse eventResponse = eventMapper.toResponse(savedEvent);
        EventOccurrenceResponse occurrenceResponse = occurrenceMapper.toResponse(savedOccurrence);

        return new CreateEventResponse(
                eventResponse,
                occurrenceResponse,
                "Evento creado exitosamente"
        );
    }

    @Transactional(readOnly = true)
    public Page<EventManagementResponse> getMyEvents(Long userId, Pageable pageable) {
        return eventRepository.findBySpecialistUserId(userId, pageable)
                .map(this::toManagementResponse);
    }

    @Transactional(readOnly = true)
    public EventManagementResponse getManagementEvent(Long id, Long userId, boolean admin) {
        return toManagementResponse(getManagedEvent(id, userId, admin));
    }

    @Transactional
    public EventManagementResponse updateEvent(
            Long id,
            EventUpsertRequest request,
            Long userId,
            boolean admin) {
        Event event = getManagedEvent(id, userId, admin);
        eventMapper.updateEntity(request, event);
        event.setCurrency(request.currency().toUpperCase(Locale.ROOT));
        event.setCategory(resolveActiveCategory(request.categoryId()));
        event.setExperienceType(resolveActiveExperienceType(request.experienceTypeId()));
        if (admin && !event.getSpecialist().getId().equals(request.specialistId())) {
            event.setSpecialist(specialistProfileRepository.findById(request.specialistId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Especialista no encontrado con ID: " + request.specialistId())));
        }
        return toManagementResponse(eventRepository.save(event));
    }

    @Transactional
    public EventManagementResponse updateEventStatus(
            Long id,
            EventStatusUpdateRequest request,
            Long userId,
            boolean admin) {
        Event event = getManagedEvent(id, userId, admin);
        if (request.status() == EventStatus.CANCELADO) {
            eventCancellation.cancelActiveBookings(
                    occurrenceRepository.findByEventIdOrderByStartsAtAsc(id), userId, BookingTransitions.EVENT_CANCELLED);
        }
        event.setStatus(request.status());
        return toManagementResponse(eventRepository.save(event));
    }

    @Transactional
    public EventOccurrenceResponse addOccurrence(
            Long eventId,
            EventOccurrenceRequest request,
            Long userId,
            boolean admin) {
        Event event = getManagedEvent(eventId, userId, admin);
        EventOccurrence occurrence = occurrenceMapper.toEntity(request);
        occurrence.setEvent(event);
        configureOccurrence(occurrence, event, request);
        return occurrenceMapper.toResponse(persistOccurrence(occurrence));
    }

    @Transactional
    public EventOccurrenceResponse updateOccurrence(
            Long occurrenceId,
            EventOccurrenceRequest request,
            Long userId,
            boolean admin) {
        EventOccurrence occurrence = getManagedOccurrence(occurrenceId, userId, admin);
        occurrence.setStartsAt(request.startsAt());
        occurrence.setEndsAt(request.endsAt());
        occurrence.setCapacity(request.capacity());
        configureOccurrence(occurrence, occurrence.getEvent(), request);
        return occurrenceMapper.toResponse(persistOccurrence(occurrence));
    }

    @Transactional
    public EventOccurrenceResponse updateOccurrenceStatus(
            Long occurrenceId,
            EventOccurrenceStatusUpdateRequest request,
            Long userId,
            boolean admin) {
        EventOccurrence occurrence = getManagedOccurrence(occurrenceId, userId, admin);
        if (request.status() == EventOccurrenceStatus.CANCELADA) {
            eventCancellation.cancelActiveBookings(List.of(occurrence), userId, BookingTransitions.DATE_CANCELLED);
        }
        occurrence.setStatus(request.status());
        return occurrenceMapper.toResponse(occurrenceRepository.save(occurrence));
    }

    @Transactional(readOnly = true)
    public List<EventOccurrenceAttendeeDto> getOccurrenceAttendees(Long occurrenceId, Long userId, boolean admin) {
        getManagedOccurrence(occurrenceId, userId, admin); // validates ownership
        List<EventAttendee> attendees = eventAttendeeRepository.findByOccurrenceId(occurrenceId);
        return attendees.stream().map(a -> {
            var booking = a.getEventBooking();
            var customer = booking.getCustomer();
            var user = customer.getUser();
            return new EventOccurrenceAttendeeDto(
                    a.getId(),
                    a.getAttendeeName(),
                    a.getAttendeeEmail(),
                    a.getAttendeePhone(),
                    a.getAttendanceStatus(),
                    booking.getCode(),
                    booking.getStatus(),
                    booking.getCreatedAt(),
                    customer.getFirstNames() + " " + customer.getLastNames(),
                    user.getEmail(),
                    customer.getPhone()
            );
        }).toList();
    }

    @Transactional
    public void registerAttendance(Long occurrenceId, Long attendeeId, AttendanceStatus status,
                                   Long userId, boolean admin) {
        getManagedOccurrence(occurrenceId, userId, admin);
        EventOccurrence occurrence = occurrenceRepository.findLockedById(occurrenceId)
                .orElseThrow(() -> new ResourceNotFoundException("Fecha del evento no encontrada."));
        if (status == AttendanceStatus.PENDIENTE) {
            throw new IllegalArgumentException("Indica si el participante asistió.");
        }
        var attendee = eventAttendeeRepository.findForOccurrence(attendeeId, occurrenceId)
                .orElseThrow(() -> new ResourceNotFoundException("Participante no encontrado para esta fecha."));
        var current = attendee.getAttendanceStatus();
        if (current == status) {
            return;
        }
        if (current != AttendanceStatus.PENDIENTE
                || occurrence.getStartsAt().isAfter(clock.instant())
                || occurrence.getStatus() == EventOccurrenceStatus.CANCELADA) {
            throw new BookingConflictException("La asistencia no se puede modificar.");
        }
        BookingStatus bookingStatus = attendee.getEventBooking().getStatus();
        if (bookingStatus != BookingStatus.CONFIRMADA && bookingStatus != BookingStatus.COMPLETADA) {
            throw new BookingConflictException("La reserva debe estar confirmada.");
        }
        attendee.setAttendanceStatus(status);
        if (status == AttendanceStatus.ASISTIO) {
            attendancePoints.credit(attendee, occurrence.getEvent());
        }
    }

    @Transactional(readOnly = true)
    public Page<EventCardResponse> getAllActiveEvents(EventFilterRequest filter, Pageable pageable) {
        Sort.Order startsAtOrder = startsAtOrder(pageable);
        Specification<Event> spec = EventSpecification.publicListing(
                filter,
                startsAtOrder == null ? null : startsAtOrder.getDirection(),
                clock.instant()
        );
        Pageable repositoryPageable = withoutStartsAtSort(pageable);

        return eventCardAssembler.toPage(eventRepository.findAll(spec, repositoryPageable));
    }

    @Transactional(readOnly = true)
    public EventDetailResponse getEventDetail(Long id, Long viewerId, boolean admin) {
        Event event = getEventOrThrow(id);
        requireVisible(event, viewerId, admin);
        return eventMapper.toDetailResponse(
                event,
                resolveCoverImageUrl(event.getId()),
                resolveGalleryImages(event.getId()),
                campaignBadgeLookup.openBadges(event.getId(), clock.instant()));
    }

    @Transactional
    public EventManagementResponse addGalleryImage(Long id, MultipartFile file, Long userId, boolean admin) {
        Event event = getManagedEvent(id, userId, admin);

        List<EventImage> existing = eventImageRepository.findByEventIdOrderBySortOrderAscIdAsc(id);
        if (existing.size() >= MAX_EVENT_IMAGES) {
            throw new BusinessLogicException("Ya alcanzaste el maximo de " + MAX_EVENT_IMAGES + " imagenes para este evento.");
        }

        String url = imageStorageService.saveEventImage(file, id);

        EventImage image = new EventImage();
        image.setEvent(event);
        image.setUrl(url);
        image.setCover(existing.isEmpty());
        image.setSortOrder((short) existing.size());
        eventImageRepository.save(image);

        return toManagementResponse(event);
    }

    @Transactional
    public EventManagementResponse deleteGalleryImage(Long id, Long imageId, Long userId, boolean admin) {
        Event event = getManagedEvent(id, userId, admin);

        EventImage image = eventImageRepository.findById(imageId)
                .filter(candidate -> candidate.getEvent().getId().equals(id))
                .orElseThrow(() -> new ResourceNotFoundException("Imagen no encontrada con ID: " + imageId));

        boolean wasCover = image.isCover();
        imageStorageService.deleteImage(image.getUrl());
        eventImageRepository.delete(image);

        if (wasCover) {
            eventImageRepository.findByEventIdOrderBySortOrderAscIdAsc(id).stream()
                    .findFirst()
                    .ifPresent(next -> {
                        next.setCover(true);
                        eventImageRepository.save(next);
                    });
        }

        return toManagementResponse(event);
    }

    private List<EventImageResponse> resolveGalleryImages(Long eventId) {
        return eventImageRepository.findByEventIdOrderBySortOrderAscIdAsc(eventId).stream()
                .map(eventMapper::toImageResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<EventCardResponse> getSimilarEvents(Long id, Pageable pageable) {
        Event event = getEventOrThrow(id);
        Specification<Event> spec = EventSpecification.isPublished()
                .and(EventSpecification.hasProgrammedOccurrenceBetween(clock.instant(), null))
                .and(EventSpecification.excludeEvent(event.getId()))
                .and(EventSpecification.hasCategory(event.getCategory().getId()))
                .and(EventSpecification.hasDifferentSpecialist(event.getSpecialist().getId()))
                .and(orderByStartsAtIfRequested(pageable));

        return eventCardAssembler.toPage(eventRepository.findAll(spec, withoutStartsAtSort(pageable)));
    }

    @Transactional(readOnly = true)
    public Page<EventCardResponse> getOrganizerEvents(Long id, Pageable pageable) {
        Event event = getEventOrThrow(id);
        Specification<Event> spec = EventSpecification.isPublished()
                .and(EventSpecification.hasProgrammedOccurrenceBetween(clock.instant(), null))
                .and(EventSpecification.excludeEvent(event.getId()))
                .and(EventSpecification.hasSpecialist(event.getSpecialist().getId()))
                .and(orderByStartsAtIfRequested(pageable));

        return eventCardAssembler.toPage(eventRepository.findAll(spec, withoutStartsAtSort(pageable)));
    }

    /** Un evento sin publicar solo lo ven su profesional y los administradores. Los cancelados siguen visibles. */
    private void requireVisible(Event event, Long viewerId, boolean admin) {
        boolean unpublished = event.getStatus() == EventStatus.BORRADOR || event.getStatus() == EventStatus.REVISION;
        if (unpublished && !admin && !event.getSpecialist().getUser().getId().equals(viewerId)) {
            throw new ResourceNotFoundException("Evento no encontrado con ID: " + event.getId());
        }
    }

    private Event getEventOrThrow(Long id) {
        return eventRepository.findDetailById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Evento no encontrado con ID: " + id));
    }

    private Event getManagedEvent(Long id, Long userId, boolean admin) {
        Event event = eventRepository.findDetailById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Evento no encontrado con ID: " + id));
        if (!admin && !event.getSpecialist().getUser().getId().equals(userId)) {
            throw new AccessDeniedException("No puedes gestionar eventos de otro profesional.");
        }
        return event;
    }

    private EventOccurrence getManagedOccurrence(Long id, Long userId, boolean admin) {
        EventOccurrence occurrence = occurrenceRepository.findManagementById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Ocurrencia no encontrada con ID: " + id));
        if (!admin && !occurrence.getEvent().getSpecialist().getUser().getId().equals(userId)) {
            throw new AccessDeniedException("No puedes gestionar ocurrencias de otro profesional.");
        }
        return occurrence;
    }

    private SpecialistProfile resolveManagedSpecialist(Long requestedId, Long userId, boolean admin) {
        if (admin) {
            return specialistProfileRepository.findById(requestedId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Especialista no encontrado con ID: " + requestedId));
        }
        SpecialistProfile specialist = specialistProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "El usuario autenticado no tiene perfil profesional."));
        if (!specialist.getId().equals(requestedId)) {
            throw new AccessDeniedException("No puedes crear eventos para otro profesional.");
        }
        return specialist;
    }

    private ExperienceType resolveActiveExperienceType(Long id) {
        ExperienceType type = experienceTypeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Tipo de experiencia no encontrado con ID: " + id));
        if (!type.isActive()) {
            throw new BusinessLogicException("El tipo de experiencia seleccionado esta inactivo.");
        }
        return type;
    }

    private Category resolveActiveCategory(Long id) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Categoria no encontrada con ID: " + id));
        if (!category.isActive()) {
            throw new BusinessLogicException("La categoria seleccionada esta inactiva.");
        }
        return category;
    }

    private EventManagementResponse toManagementResponse(Event event) {
        List<EventOccurrenceResponse> occurrences = occurrenceRepository
                .findByEventIdOrderByStartsAtAsc(event.getId())
                .stream()
                .map(occurrenceMapper::toResponse)
                .toList();
        return new EventManagementResponse(
                eventMapper.toDetailResponse(event, resolveCoverImageUrl(event.getId()), resolveGalleryImages(event.getId()), List.of()),
                event.getStatus(),
                event.getSpecialist().getId(),
                occurrences);
    }

    private String resolveCoverImageUrl(Long eventId) {
        return eventImageRepository.findFirstByEventIdOrderByCoverDescSortOrderAscIdAsc(eventId)
                .map(EventImage::getUrl)
                .orElse(null);
    }

    private void configureOccurrence(
            EventOccurrence occurrence,
            Event event,
            EventOccurrenceRequest request) {
        occurrence.setLocation(null);
        occurrence.setMeetingLink(null);
        if (event.getModality() == EventModality.ONLINE) {
            if (request.meetingLink() == null) {
                throw new BusinessLogicException(
                        "Los datos de la reunion son obligatorios para eventos online.");
            }
            MeetingLink link = meetingLinkMapper.toEntity(request.meetingLink());
            link.setEventOccurrence(occurrence);
            occurrence.setMeetingLink(link);
        } else {
            if (request.location() == null) {
                throw new BusinessLogicException(
                        "Los datos de la ubicacion son obligatorios para eventos presenciales.");
            }
            Location location = locationMapper.toEntity(request.location());
            City city = cityRepository.findById(request.location().cityId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "No se encontró la ciudad con ID: " + request.location().cityId()));
            location.setCity(city);
            occurrence.setLocation(locationRepository.save(location));
        }
    }

    private EventOccurrence persistOccurrence(EventOccurrence occurrence) {
        MeetingLink link = occurrence.getMeetingLink();
        if (link == null) {
            return occurrenceRepository.save(occurrence);
        }

        occurrence.setMeetingLink(null);
        EventOccurrence saved = occurrenceRepository.save(occurrence);
        link.setEventOccurrence(saved);
        MeetingLink savedLink = meetingLinkRepository.save(link);
        saved.setMeetingLink(savedLink);
        return occurrenceRepository.save(saved);
    }

    private Specification<Event> orderByStartsAtIfRequested(Pageable pageable) {
        Sort.Order startsAtOrder = startsAtOrder(pageable);
        return startsAtOrder == null
                ? (root, query, cb) -> cb.conjunction()
                : EventSpecification.orderByNextProgrammedOccurrence(startsAtOrder.getDirection());
    }

    private Sort.Order startsAtOrder(Pageable pageable) {
        return pageable.getSort().getOrderFor("startsAt");
    }

    private Pageable withoutStartsAtSort(Pageable pageable) {
        if (startsAtOrder(pageable) == null) {
            return pageable;
        }

        List<Sort.Order> orders = pageable.getSort().stream()
                .filter(order -> !"startsAt".equals(order.getProperty()))
                .toList();
        Sort sort = orders.isEmpty() ? Sort.unsorted() : Sort.by(orders);

        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }

}
